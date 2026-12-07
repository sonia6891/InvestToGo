import SwiftUI

// The skin component kit. Each component reads the current skin from the environment and switches on
// `skin.style.<kind>`; screens use these and never ask which skin is active. Values follow the approved
// four-skin canvas (black-gold / pixel / stitch / sketch).
//
// Chips, the search field and cards have no kind of their own in skins.json: they follow `style.button`, the
// family they are drawn with on the canvas. The form controls (segments, fields, switches, bars, rows, sections)
// are in SkinControls.swift.

// MARK: - Buttons

/// The skin's button chrome around any label: hexagon (black-gold), block with hard shadow and white frame (pixel),
/// red paper with a sewn seam (stitch), wobbly hand-drawn box (sketch). Primary is the filled call to action.
struct SkinButtonChrome<Label: View>: View {
    @Environment(\.skin) private var skin
    @Environment(\.motionReduced) private var reduceMotion
    var primary: Bool
    var pressed: Bool
    /// Side padding; nil uses the skin's own. Smaller when two buttons share a row.
    var horizontal: CGFloat?
    /// Seed of the hand-drawn outline.
    var seed: UInt64
    /// Spreads the button over the full width it is offered (a form's main action), label centred.
    var stretch: Bool
    /// Black-gold only: a primary hexagon filled with the skin's accent instead of its ink (the dex card's 「加入口袋」,
    /// 使用者 2026-12-07). The other skins' primary buttons already fill with their accent, so it changes nothing there.
    var accent: Bool
    let label: Label

    init(primary: Bool, pressed: Bool = false, horizontal: CGFloat? = nil, seed: UInt64 = 1, stretch: Bool = false,
         accent: Bool = false, @ViewBuilder label: () -> Label) {
        self.primary = primary; self.pressed = pressed; self.horizontal = horizontal; self.seed = seed; self.stretch = stretch
        self.accent = accent
        self.label = label()
    }

    /// The label, spread over the full width when `stretch`, so the chrome behind it is too.
    @ViewBuilder private func spread<V: View>(_ view: V) -> some View {
        if stretch { view.frame(maxWidth: .infinity) } else { view }
    }

    var body: some View {
        styled
            // Long labels at large text sizes wrap to a second line rather than being cut or shrunk.
            .lineLimit(2).multilineTextAlignment(.center)
            .frame(minWidth: 44, minHeight: 44)
            .contentShape(Rectangle())
            // Pressing shrinks the button slightly; with Reduce Motion it only dims.
            .scaleEffect(pressed && !reduceMotion ? 0.96 : 1)
            .opacity(pressed && reduceMotion ? 0.7 : 1)
            .animation(.easeOut(duration: 0.1), value: pressed)
    }

    @ViewBuilder private var styled: some View {
        switch skin.style.button {
        case .hex:
            // Primary: solid ink hexagon, dark text (or the accent with `accent`). Secondary: outline; fills with ink
            // while pressed.
            let filled = primary || pressed
            let gold = primary && accent
            let fill = gold ? skin.color(\.accent) : skin.color(\.ink)
            spread(label).skinFont(.title(primary ? 16 : 15)).tracking(primary ? 2 : 1.5)
                .foregroundStyle(gold ? skin.onFill(skin.colors.accent) : (filled ? skin.color(\.page) : skin.color(\.ink)))
                .padding(.horizontal, horizontal ?? (primary ? 46 : 32)).padding(.vertical, primary ? 13 : 11)
                .background(HexagonShape().fill(filled ? fill : skin.color(\.page)))
                .overlay(HexagonShape().strokeBorder(fill, lineWidth: 2))
        case .pixelBlock:
            // Primary: accent block, 2pt white frame, 4pt hard shadow, "▶" lead. Secondary: cyan outline block.
            spread(HStack(spacing: 8) {
                // U+FE0E keeps the triangle a text glyph instead of the play-button emoji.
                if primary { Text("\u{25B6}\u{FE0E}").accessibilityHidden(true) }
                label
            })
            .skinFont(.title(primary ? 18 : 16))
            .foregroundStyle(primary ? skin.color(\.ink) : skin.extra(1, or: \.accent))
            .padding(.horizontal, horizontal ?? (primary ? 30 : 24)).padding(.vertical, primary ? 11 : 9)
            .background(Rectangle().fill(primary ? skin.color(\.accent) : skin.color(\.page)).hardShadow(skin.extra(2, or: \.line)))
            .overlay(Rectangle().strokeBorder(primary ? skin.color(\.ink) : skin.extra(1, or: \.accent), lineWidth: primary ? 2 : 3))
            .offset(x: pressed && !reduceMotion ? 2 : 0, y: pressed && !reduceMotion ? 2 : 0)
        case .paperStitch:
            // Primary: accent paper, cream seam. Secondary: cream paper, navy seam and text.
            let navy = skin.extra(0, or: \.ink)
            spread(label).skinFont(.title(primary ? 16 : 15)).tracking(primary ? 2 : 1)
                .foregroundStyle(primary ? skin.color(\.card) : navy)
                .padding(.horizontal, horizontal ?? (primary ? 40 : 26)).padding(.vertical, primary ? 13 : 10)
                .background(RoundedRectangle(cornerRadius: 10).fill(primary ? skin.color(\.accent) : skin.color(\.card)).paperShadow())
                .overlay(StitchSeam(color: primary ? skin.color(\.card) : navy, cornerRadius: 10, inset: 6, lineWidth: 2))
        case .sketchBox:
            // A wobbly ink box; the primary one is coloured in with the highlighter yellow.
            spread(label).skinFont(.title(primary ? 17 : 15))
                .foregroundStyle(skin.color(\.ink))
                .padding(.horizontal, horizontal ?? (primary ? 40 : 26)).padding(.vertical, primary ? 12 : 9)
                .background(SketchBoxShape(seed: seed, overshoot: false).fill(primary ? skin.color(\.accent) : (pressed ? skin.color(\.line) : Color.clear)))
                .overlay(SketchBoxShape(seed: seed).stroke(skin.color(\.ink), style: StrokeStyle(lineWidth: primary ? 2.5 : 2, lineCap: .round, lineJoin: .round)))
        }
    }
}

/// The skin's button look for `Button` and `NavigationLink`.
struct SkinButtonStyle: ButtonStyle {
    var primary = true
    var horizontal: CGFloat? = nil
    var seed: UInt64 = 1
    /// Full width, for a form's main action.
    var stretch = false
    /// Black-gold's primary hexagon in the accent instead of the ink (see `SkinButtonChrome.accent`).
    var accent = false
    func makeBody(configuration: Configuration) -> some View {
        SkinButtonChrome(primary: primary, pressed: configuration.isPressed, horizontal: horizontal, seed: seed, stretch: stretch,
                         accent: accent) {
            configuration.label
        }
    }
}

/// A text button in the skin's style, at least 44×44.
struct SkinButton: View {
    let title: String
    var primary: Bool
    let action: () -> Void
    init(_ title: String, primary: Bool = true, action: @escaping () -> Void) {
        self.title = title; self.primary = primary; self.action = action
    }
    var body: some View {
        Button(action: action) { Text(title) }
            .buttonStyle(SkinButtonStyle(primary: primary, seed: SkinSeed.of(title)))
    }
}

// MARK: - Tags and chips

/// A small label: hexagon outline (black-gold), yellow block with pink hard shadow (pixel), cream paper strip with a
/// red seam (stitch), highlighter stroke under the text (sketch). `tint` colours the text, e.g. a gain or loss in the
/// skin's up / down colour; the pixel tag then turns into an outline so the colour stays readable.
struct SkinTag: View {
    @Environment(\.skin) private var skin
    let text: String
    let tint: Color?
    init(_ text: String, tint: Color? = nil) { self.text = text; self.tint = tint }

    var body: some View {
        switch skin.style.tag {
        case .hexOutline:
            // Tags are short, so their ends are cut deeper than buttons' (half the height, as on the canvas).
            Text(text).skinFont(.title(11)).tracking(0.9)
                .foregroundStyle(tint ?? skin.color(\.ink))
                .padding(.horizontal, 15).padding(.vertical, 4)
                .background(HexagonShape(cut: 0.5).fill(skin.color(\.page)))
                .overlay(HexagonShape(cut: 0.5).strokeBorder(skin.color(\.ink), lineWidth: 1.5))
        case .pixelBlock:
            if let tint {
                Text(text).skinFont(.title(12))
                    .foregroundStyle(tint)
                    .padding(.horizontal, 10).padding(.vertical, 3)
                    .background(Rectangle().fill(skin.color(\.page)).hardShadow(skin.color(\.accent), offset: 3))
                    .overlay(Rectangle().strokeBorder(tint, lineWidth: 2))
            } else {
                Text(text).skinFont(.title(12))
                    .foregroundStyle(skin.color(\.page))
                    .padding(.horizontal, 10).padding(.vertical, 3)
                    .background(Rectangle().fill(skin.extra(0, or: \.accent)).hardShadow(skin.color(\.accent), offset: 3))
            }
        case .paperStrip:
            Text(text).skinFont(.title(11))
                .foregroundStyle(tint ?? skin.color(\.accent))
                .padding(.horizontal, 13).padding(.vertical, 5)
                .background(RoundedRectangle(cornerRadius: 4).fill(skin.color(\.card)).paperShadow())
                .overlay(StitchSeam(color: skin.color(\.accent), cornerRadius: 4, inset: 3, lineWidth: 1.2))
        case .highlighter:
            Text(text).skinFont(.title(13))
                .foregroundStyle(tint ?? skin.color(\.ink))
                .padding(.horizontal, 6)
                .background {
                    GeometryReader { g in
                        Rectangle().fill(skin.color(\.accent))
                            .frame(width: g.size.width, height: g.size.height * 0.35)
                            .offset(y: g.size.height * 0.55)
                    }
                }
        }
    }
}

/// A filter chip. The visible chip is compact; its tap area is at least 44×44.
struct SkinChip: View {
    @Environment(\.skin) private var skin
    let text: String
    let selected: Bool
    let action: () -> Void
    init(_ text: String, selected: Bool, action: @escaping () -> Void) {
        self.text = text; self.selected = selected; self.action = action
    }

    var body: some View {
        Button(action: action) {
            chip.frame(minWidth: 44, minHeight: 44).contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(selected ? .isSelected : [])
    }

    @ViewBuilder private var chip: some View {
        switch skin.style.button {
        case .hex:
            Text(text).skinFont(.title(12))
                .foregroundStyle(selected ? skin.color(\.page) : skin.color(\.sub))
                .padding(.horizontal, 14).padding(.vertical, 7)
                .background(HexagonShape().fill(selected ? skin.color(\.ink) : skin.color(\.page)))
                .overlay(HexagonShape().strokeBorder(selected ? skin.color(\.ink) : skin.color(\.dim), lineWidth: 2))
        case .pixelBlock:
            Text(text).skinFont(.title(13))
                .foregroundStyle(selected ? skin.color(\.page) : skin.color(\.sub))
                .padding(.horizontal, 11).padding(.vertical, 6)
                .background(Rectangle().fill(selected ? skin.extra(1, or: \.accent) : Color.clear).hardShadow(selected ? skin.extra(2, or: \.line) : .clear, offset: 3))
                .overlay(Rectangle().strokeBorder(selected ? Color.clear : skin.color(\.dim), lineWidth: 2))
        case .paperStitch:
            Text(text).skinFont(.title(12))
                .foregroundStyle(selected ? skin.color(\.card) : skin.color(\.sub))
                .padding(.horizontal, 13).padding(.vertical, 7)
                .background(RoundedRectangle(cornerRadius: 8).fill(selected ? skin.extra(0, or: \.accent) : skin.color(\.card)).paperShadow())
                .overlay(StitchSeam(color: selected ? skin.color(\.card) : skin.color(\.dim), cornerRadius: 8, inset: 3, lineWidth: 1.2))
        case .sketchBox:
            let seed = SkinSeed.of(text)
            Text(text).skinFont(.title(13))
                .foregroundStyle(selected ? skin.color(\.ink) : skin.color(\.sub))
                .padding(.horizontal, 13).padding(.vertical, 6)
                .background(SketchBoxShape(seed: seed, wobble: 1.6, overshoot: false).fill(selected ? skin.color(\.accent) : Color.clear))
                .overlay(SketchBoxShape(seed: seed, wobble: 1.6).stroke(selected ? skin.color(\.ink) : skin.color(\.dim), style: StrokeStyle(lineWidth: 2, lineCap: .round, lineJoin: .round)))
        }
    }
}

// MARK: - Search field

/// The search box: hexagon outline (black-gold), dark terminal block with a cyan frame and ">" prompt (pixel),
/// cream paper with a navy seam (stitch), wobbly ink box (sketch).
struct SkinSearchField: View {
    @Environment(\.skin) private var skin
    @Binding var text: String
    let prompt: String
    /// The text field's own focus and accessibility identifier, which modifiers on the whole box cannot reach.
    private let focus: FocusState<Bool>.Binding?
    private let identifier: String?
    init(text: Binding<String>, prompt: String, focus: FocusState<Bool>.Binding? = nil, identifier: String? = nil) {
        _text = text; self.prompt = prompt; self.focus = focus; self.identifier = identifier
    }

    private var isPixel: Bool { skin.style.button == .pixelBlock }

    private var field: some View {
        HStack(spacing: 10) {
            Group {
                if isPixel { Text(">").skinFont(.body(14)) } else { Image(systemName: "magnifyingglass").font(.system(size: 13, weight: .semibold)) }
            }
            .foregroundStyle(skin.color(\.dim))
            .accessibilityHidden(true)
            input
                .skinFont(.body(isPixel ? 14 : 13))
                .foregroundStyle(skin.color(\.ink))
                .tint(skin.color(\.accent))
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
                .submitLabel(.search)
        }
        .frame(minHeight: 44)
    }

    @ViewBuilder private var input: some View {
        let field = TextField("", text: $text, prompt: Text(prompt).foregroundStyle(skin.color(\.dim)))
            .modifier(OptionalIdentifier(identifier: identifier))
        if let focus { field.focused(focus) } else { field }
    }

    var body: some View {
        switch skin.style.button {
        case .hex:
            field.padding(.horizontal, 26).padding(.vertical, 2)
                .background(HexagonShape().fill(skin.color(\.page)))
                .overlay(HexagonShape().strokeBorder(skin.color(\.ink), lineWidth: 2))
        case .pixelBlock:
            field.padding(.horizontal, 16).padding(.vertical, 2)
                .background(Rectangle().fill(skin.extra(2, or: \.card)))
                .overlay(Rectangle().strokeBorder(skin.extra(1, or: \.accent), lineWidth: 3))
        case .paperStitch:
            field.padding(.horizontal, 18).padding(.vertical, 4)
                .background(RoundedRectangle(cornerRadius: 10).fill(skin.color(\.card)).paperShadow())
                .overlay(StitchSeam(color: skin.extra(0, or: \.ink), cornerRadius: 10, inset: 6, lineWidth: 2).allowsHitTesting(false))
        case .sketchBox:
            field.padding(.horizontal, 18).padding(.vertical, 2)
                .background(SketchBoxShape(seed: 21, wobble: 2, overshoot: false).fill(skin.color(\.card)))
                .overlay(SketchBoxShape(seed: 21, wobble: 2).stroke(skin.color(\.ink), style: StrokeStyle(lineWidth: 2, lineCap: .round, lineJoin: .round)).allowsHitTesting(false))
        }
    }
}

/// Sets an accessibility identifier only when there is one, so fields without one are not given an empty id.
private struct OptionalIdentifier: ViewModifier {
    let identifier: String?
    @ViewBuilder func body(content: Content) -> some View {
        if let identifier { content.accessibilityIdentifier(identifier) } else { content }
    }
}

// MARK: - Check circle

/// A quest's done mark: white disc with a dark tick (black-gold), yellow square (pixel), navy disc / dashed ring
/// (stitch), hand-drawn circle with a one-stroke tick (sketch). Undone is an empty outline.
struct SkinCheck: View {
    @Environment(\.skin) private var skin
    let done: Bool
    var size: CGFloat
    init(done: Bool, size: CGFloat = 20) { self.done = done; self.size = size }

    private var tickStyle: StrokeStyle { StrokeStyle(lineWidth: max(2, size * 0.15), lineCap: .round, lineJoin: .round) }

    var body: some View {
        mark
            .frame(width: size, height: size)
            .accessibilityElement()
            .accessibilityLabel(done ? "已完成" : "未完成")
    }

    @ViewBuilder private var mark: some View {
        switch skin.style.check {
        case .disc:
            if done {
                ZStack { Circle().fill(skin.color(\.ink)); TickShape().stroke(skin.color(\.page), style: tickStyle) }
            } else {
                Circle().strokeBorder(skin.color(\.dim), lineWidth: 2)
            }
        case .square:
            if done {
                ZStack { Rectangle().fill(skin.extra(0, or: \.accent)); TickShape().stroke(skin.color(\.page), style: tickStyle) }
            } else {
                Rectangle().strokeBorder(skin.color(\.dim), lineWidth: 2)
            }
        case .stitchDisc:
            if done {
                ZStack { Circle().fill(skin.extra(0, or: \.accent)); TickShape().stroke(skin.color(\.card), style: tickStyle) }
            } else {
                Circle().strokeBorder(skin.color(\.dim), style: StrokeStyle(lineWidth: 1.5, dash: [3, 2.5]))
            }
        case .sketchCircle:
            ZStack {
                SketchCircleShape(seed: done ? 5 : 6).stroke(done ? skin.color(\.ink) : skin.color(\.dim), style: StrokeStyle(lineWidth: 2, lineCap: .round))
                if done { SketchTickShape().stroke(skin.color(\.ink), style: StrokeStyle(lineWidth: 2.5, lineCap: .round)).padding(size * 0.12) }
            }
        }
    }
}

// MARK: - Stage

/// The hero object's backdrop: white disc in a gold ring (black-gold), cyan stepped frame (pixel), cream paper disc
/// with a red seam (stitch), nothing (sketch: the doodle stands on bare paper). `size` is the backdrop's diameter.
/// `locked` draws the same shape without its colour (an achievement not earned yet): a card disc with a hairline
/// (black-gold), an empty stepped frame (pixel), paper with a faded seam (stitch), a faint pencil ring (sketch).
struct SkinStage<Content: View>: View {
    @Environment(\.skin) private var skin
    let size: CGFloat
    let locked: Bool
    let content: Content
    init(size: CGFloat, locked: Bool = false, @ViewBuilder content: () -> Content) {
        self.size = size; self.locked = locked; self.content = content()
    }

    var body: some View {
        ZStack {
            Group {
                if locked { lockedBackdrop } else { backdrop }
            }
            .accessibilityHidden(true)
            content
        }
        .frame(width: size, height: size)
    }

    @ViewBuilder private var lockedBackdrop: some View {
        switch skin.style.stage {
        case .discRing:
            Circle().fill(skin.color(\.card))
                .overlay(Circle().strokeBorder(skin.color(\.line), lineWidth: 2))
        case .pixelFrame:
            ZStack {
                SteppedFrameShape(step: max(4, size / 18)).fill(skin.color(\.card))
                SteppedFrameShape(step: max(4, size / 18)).stroke(skin.color(\.dim), lineWidth: 2)
            }
        case .paperDisc:
            ZStack {
                Circle().fill(skin.color(\.card)).paperShadow(x: 2, y: 3)
                StitchSeam(color: skin.color(\.dim), cornerRadius: 0, inset: max(4, size / 14), lineWidth: 1.5, circle: true)
            }
        case .none:
            SketchCircleShape(seed: 41)
                .stroke(skin.color(\.dim), style: StrokeStyle(lineWidth: 2, lineCap: .round, dash: [6, 5]))
                .padding(size * 0.06)
        }
    }

    @ViewBuilder private var backdrop: some View {
        switch skin.style.stage {
        case .discRing:
            ZStack {
                Circle().fill(skin.color(\.accent))
                Circle().fill(skin.color(\.ink)).padding(size * 0.07)
            }
        case .pixelFrame:
            ZStack {
                SteppedFrameShape(step: 12).fill(skin.extra(1, or: \.accent))
                SteppedFrameShape(step: 12).fill(skin.color(\.card)).padding(18)
            }
        case .paperDisc:
            ZStack {
                Circle().fill(skin.color(\.card)).paperShadow(x: 3, y: 4)
                StitchSeam(color: skin.color(\.accent), cornerRadius: 0, inset: 11, lineWidth: 2.5, circle: true)
            }
        case .none:
            Color.clear
        }
    }
}

// MARK: - Background decoration

/// Which screen a decoration is drawn for: the lobby gets the full set, the splash most of it, other pages a hint.
enum DecorPage { case lobby, splash, other }

/// The flat background decoration of a skin (spec 3.3, 7.1). It never sits under text or controls: give it the
/// frame of the screen's hero / stage zone, and it draws around that zone's centre (where the stage goes) and along
/// its left and right edges. Shapes are laid out on a 390pt-wide design and scaled uniformly, so circles stay round.
/// Behind content, never tappable, hidden from VoiceOver. With `drifts` (the living lobby, spec 5.1) the whole drawing
/// floats a few points to and fro; the shapes themselves never change.
struct SkinDecor: View {
    @Environment(\.skin) private var skin
    let page: DecorPage
    var drifts: Bool
    /// Behind the mascot's stage the black-gold shards step back, so they do not fight the character.
    var soft: Bool
    /// How much of the black-gold shards shows when `soft`.
    static let softRays = 0.22
    init(page: DecorPage, drifts: Bool = false, soft: Bool = false) { self.page = page; self.drifts = drifts; self.soft = soft }

    var body: some View {
        Canvas { context, size in
            // x in the 390pt design, y relative to the zone's centre; one scale for both axes.
            let s = size.width / 390
            let frame = Frame(scale: s, center: size.height / 2, height: size.height / s)
            switch skin.style.decor {
            case .rays: rays(&context, frame)
            case .pixelStars: pixelStars(&context, frame)
            case .seams: seams(&context, frame)
            case .doodles: doodles(&context, frame)
            case .stalks: stalks(&context, frame)
            }
        }
        .opacity(fade)
        .modifier(DecorDrift(enabled: drifts))
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }

    /// The whole drawing fades at once, so shapes cut out of one another fade once.
    private var fade: Double {
        if soft, case .rays = skin.style.decor { return Self.softRays }
        return 1
    }

    /// A slow float: ±2pt across (so the edge shapes never leave a gap) every 11 s, ±4pt up and down every 7 s, in
    /// the skin's steps. Only the drawing's position changes; the canvas is not redrawn.
    private struct DecorDrift: ViewModifier {
        var enabled: Bool
        @Environment(\.skin) private var skin
        func body(content: Content) -> some View {
            let motion = SkinMotion.of(skin)
            TimelineView(.animation(minimumInterval: motion.frameInterval, paused: !enabled)) { timeline in
                let t = motion.clock(timeline.date.timeIntervalSinceReferenceDate)
                content.offset(x: enabled ? 2 * CGFloat(sin(2 * .pi * t / 11)) : 0,
                               y: enabled ? 4 * CGFloat(sin(2 * .pi * t / 7 + 1)) : 0)
            }
        }
    }

    /// Maps design points (x 0…390, y offset from the zone centre) to the canvas.
    private struct Frame {
        var scale: CGFloat, center: CGFloat
        /// The zone's height in design points.
        var height: CGFloat
        var half: CGFloat { height / 2 }
        func pt(_ x: CGFloat, _ y: CGFloat) -> CGPoint { CGPoint(x: x * scale, y: center + y * scale) }
        func rect(_ x: CGFloat, _ y: CGFloat, _ w: CGFloat, _ h: CGFloat) -> CGRect { CGRect(origin: pt(x, y), size: CGSize(width: w * scale, height: h * scale)) }
        func polygon(_ points: [(CGFloat, CGFloat)]) -> Path {
            var p = Path()
            p.addLines(points.map { pt($0.0, $0.1) })
            p.closeSubpath()
            return p
        }
    }

    /// Black-gold: flat shards converging on the stage, crescents at the left and right edges. Other pages keep two
    /// slivers in the top-right corner.
    private func rays(_ context: inout GraphicsContext, _ f: Frame) {
        let ink = skin.color(\.ink), gold = skin.color(\.accent), top = -f.half
        guard page != .other else {
            context.fill(f.polygon([(330, top), (362, top), (346, top + 90)]), with: .color(gold))
            context.fill(f.polygon([(390, top + 20), (390, top + 44), (356, top + 96)]), with: .color(ink))
            return
        }
        // Shards point at the stage from the top and sides; their tips end behind it.
        context.fill(f.polygon([(176, top), (214, top), (195, -40)]), with: .color(ink))
        context.fill(f.polygon([(352, top), (376, top), (262, -30)]), with: .color(gold))
        context.fill(f.polygon([(0, 60), (110, 20), (0, 110)]), with: .color(gold))
        context.fill(f.polygon([(0, -22), (120, -10), (0, -12)]), with: .color(skin.extra(0, or: \.accent)))
        context.fill(f.polygon([(390, 40), (270, 50), (390, 52)]), with: .color(skin.extra(1, or: \.accent)))
        // Crescents hug the edges, mostly in the side margins beside the stage.
        crescent(&context, outer: f.rect(-70, -110, 130, 130), cut: f.rect(-48, -126, 124, 124), color: ink)
        crescent(&context, outer: f.rect(330, -20, 130, 130), cut: f.rect(308, -36, 124, 124), color: ink)
    }

    private func crescent(_ context: inout GraphicsContext, outer: CGRect, cut: CGRect, color: Color) {
        context.drawLayer { layer in
            layer.fill(Path(ellipseIn: outer), with: .color(color))
            layer.blendMode = .destinationOut
            layer.fill(Path(ellipseIn: cut), with: .color(.black))
        }
    }

    /// Pixel: square stars at the sides; stepped hills along the bottom of the lobby's zone.
    private func pixelStars(_ context: inout GraphicsContext, _ f: Frame) {
        let white = skin.color(\.ink), yellow = skin.extra(0, or: \.accent), pink = skin.color(\.accent), cyan = skin.extra(1, or: \.accent)
        let stars: [(CGFloat, CGFloat, CGFloat, Color)] = [(30, -120, 6, white), (346, -130, 8, yellow), (360, -60, 4, white), (24, 30, 4, pink),
                                                          (352, 60, 6, white), (50, -60, 4, cyan), (300, -150, 4, white)]
        for (x, y, w, c) in stars { context.fill(Path(f.rect(x, y, w, w)), with: .color(c)) }
        guard page == .lobby else { return }
        let base = f.half
        var hills = Path()
        var point = (CGFloat(0), base - 40)
        hills.move(to: f.pt(point.0, point.1))
        let steps: [(CGFloat, CGFloat)] = [(40, 0), (0, -20), (40, 0), (0, -20), (50, 0), (0, 20), (40, 0), (0, -40), (60, 0), (0, 40), (40, 0), (0, -20), (60, 0), (0, 20), (60, 0)]
        for (dx, dy) in steps { point = (point.0 + dx, point.1 + dy); hills.addLine(to: f.pt(point.0, point.1)) }
        hills.addLine(to: f.pt(390, base)); hills.addLine(to: f.pt(0, base)); hills.closeSubpath()
        context.fill(hills, with: .color(skin.extra(2, or: \.line).opacity(0.5)))
    }

    /// Stitch: the zone is a patch sewn on with a dashed seam; the lobby adds cross-stitches in its corners.
    private func seams(_ context: inout GraphicsContext, _ f: Frame) {
        let seam = Path(roundedRect: f.rect(12, -f.half + 12, 366, f.height - 24), cornerRadius: 22 * f.scale)
        context.stroke(seam, with: .color(skin.color(\.sub).opacity(0.55)), style: StrokeStyle(lineWidth: 2 * f.scale, dash: [8 * f.scale, 7 * f.scale]))
        guard page != .other else { return }
        let colors = [skin.color(\.accent), skin.extra(0, or: \.ink), skin.extra(1, or: \.accent), skin.color(\.down)]
        let inset = min(f.half - 36, 120)
        let spots: [(CGFloat, CGFloat)] = [(40, -inset), (350, -inset), (350, inset), (40, inset)]
        for (i, spot) in spots.enumerated() {
            let (x, y) = spot
            var cross = Path()
            cross.move(to: f.pt(x - 7, y - 7)); cross.addLine(to: f.pt(x + 7, y + 7))
            cross.move(to: f.pt(x + 7, y - 7)); cross.addLine(to: f.pt(x - 7, y + 7))
            context.stroke(cross, with: .color(colors[i % colors.count]), style: StrokeStyle(lineWidth: 3 * f.scale, lineCap: .round))
        }
    }

    /// Harvest: thin rice stalks with drooping ears rise from the bottom corners of the zone: stems in rice green at the
    /// opacity of stitch's seam, ears in the skin's gold (`accent`) so they read on the paper. The last 20 points of each
    /// stem fade out instead of ending flat. The lobby gets three a side, packed against the screen's edge so the
    /// inner ones (and their ears) stay clear of a two-digit numeral's paper slip, which starts near x 70; other pages
    /// get one.
    private func stalks(_ context: inout GraphicsContext, _ f: Frame) {
        let green = skin.extra(0, or: \.down).opacity(0.55), gold = skin.color(\.accent).opacity(0.9)
        let base = f.half
        // (x at the foot, height, lean toward the page's middle), in design points
        let left: [(CGFloat, CGFloat, CGFloat)] = page == .other ? [(18, 120, 10)] : [(10, 150, 12), (24, 115, 8), (38, 85, 4)]
        let right: [(CGFloat, CGFloat, CGFloat)] = page == .other ? [(372, 120, -10)] : [(380, 150, -12), (366, 115, -8), (352, 85, -4)]
        let stroke = StrokeStyle(lineWidth: 2 * f.scale, lineCap: .round)
        let fade: CGFloat = 20
        for (x, h, lean) in left + right {
            let top = CGPoint(x: x + lean, y: base - h)
            var stem = Path()
            stem.move(to: f.pt(x, base))
            stem.addQuadCurve(to: f.pt(top.x, top.y), control: f.pt(x - lean * 0.2, base - h * 0.55))
            // Clear at the foot, full green 20 points up.
            let rise = Gradient(stops: [.init(color: green.opacity(0), location: 0), .init(color: green, location: 1)])
            context.stroke(stem, with: .linearGradient(rise, startPoint: f.pt(x, base), endPoint: f.pt(x, base - fade)), style: stroke)
            // The ear droops from the tip toward the lean, as a short curve with a few grains along it.
            let droop: CGFloat = lean > 0 ? 1 : -1
            var ear = Path()
            ear.move(to: f.pt(top.x, top.y))
            ear.addQuadCurve(to: f.pt(top.x + droop * 16, top.y + 22), control: f.pt(top.x + droop * 14, top.y - 8))
            context.stroke(ear, with: .color(gold), style: StrokeStyle(lineWidth: 3 * f.scale, lineCap: .round))
            for k in 1...3 {
                let t = CGFloat(k) / 4
                let gx = top.x + droop * 16 * t + droop * 3, gy = top.y + 22 * t * t + 2
                context.fill(Path(ellipseIn: f.rect(gx - 2.5, gy - 4, 5, 8)), with: .color(gold))
            }
        }
    }

    /// Sketch: a few pen doodles (star, wave, circle, tick) beside the lobby's stage; every other page stays blank.
    private func doodles(_ context: inout GraphicsContext, _ f: Frame) {
        // In the lobby itself the side objects stand where these marks are and their names would be crossed; the
        // skin picker's preview (not `soft`) keeps them.
        guard page == .lobby, !soft else { return }
        let style = StrokeStyle(lineWidth: 2 * f.scale, lineCap: .round, lineJoin: .round)
        let ink = GraphicsContext.Shading.color(skin.color(\.ink))
        var star = Path()
        var p = (CGFloat(330), CGFloat(-90))
        star.move(to: f.pt(p.0, p.1))
        for (dx, dy) in [(8, -14), (4, 16), (14, -6), (-10, 12), (12, 8), (-16, 0)] as [(CGFloat, CGFloat)] {
            p = (p.0 + dx, p.1 + dy); star.addLine(to: f.pt(p.0, p.1))
        }
        context.stroke(star, with: ink, style: style)
        var wave = Path()
        wave.move(to: f.pt(20, -100))
        wave.addQuadCurve(to: f.pt(42, -100), control: f.pt(30, -112))
        wave.addQuadCurve(to: f.pt(64, -100), control: f.pt(54, -88))
        context.stroke(wave, with: ink, style: style)
        context.stroke(SketchCircleShape(seed: 31).path(in: f.rect(340, 60, 21, 21)), with: ink, style: style)
        var tick = Path()
        tick.move(to: f.pt(30, 80)); tick.addLine(to: f.pt(36, 86)); tick.addLine(to: f.pt(46, 74))
        context.stroke(tick, with: ink, style: style)
    }
}

// MARK: - Images and cards

/// One of the current skin's images. Always resizable and fitted: give it a frame.
struct SkinImage: View {
    @Environment(\.skin) private var skin
    private let name: String
    init(_ name: SkinArtName) { self.name = name.rawValue }
    /// Names outside `SkinArtName`, such as the vector skins' "digit_0"…"digit_9".
    init(named name: String) { self.name = name }
    var body: some View {
        Image(skin.art.image(named: name)).resizable().interpolation(.high).scaledToFit()
    }
}

/// A content card: rounded card colour (black-gold), square block with a hard shadow (pixel), paper with a seam
/// and paper shadow (stitch), plain white sheet (sketch).
struct SkinCard<Content: View>: View {
    @Environment(\.skin) private var skin
    let content: Content
    init(@ViewBuilder content: () -> Content) { self.content = content() }

    var body: some View {
        content
            .foregroundStyle(skin.color(\.ink))
            .padding(.horizontal, 16).padding(.vertical, 12)
            .frame(maxWidth: .infinity, alignment: .leading)
            .skinCardSurface()
    }
}

/// The card surface itself, behind content that brings its own padding: what `SkinCard` draws, for the legacy `Card`
/// (any padding) and other card-shaped pieces.
struct SkinCardSurface: ViewModifier {
    @Environment(\.skin) private var skin
    @ViewBuilder func body(content: Content) -> some View {
        switch skin.style.button {
        case .hex:
            content.background(RoundedRectangle(cornerRadius: 22).fill(skin.color(\.card)))
        case .pixelBlock:
            content.background(Rectangle().fill(skin.color(\.card)).hardShadow(skin.extra(2, or: \.line)))
        case .paperStitch:
            content.padding(4)
                .background(RoundedRectangle(cornerRadius: 16).fill(skin.color(\.card)).paperShadow())
                .overlay(StitchSeam(color: skin.color(\.dim), cornerRadius: 16, inset: 6, lineWidth: 1.5).allowsHitTesting(false))
        case .sketchBox:
            content.background(RoundedRectangle(cornerRadius: 22).fill(skin.color(\.card)))
        }
    }
}

extension View {
    /// The current skin's card surface behind this view (see `SkinCardSurface`).
    func skinCardSurface() -> some View { modifier(SkinCardSurface()) }
}

// MARK: - Slots

/// A collectible's frame (a dex slot, a card's back), in the shapes `DexCardView` gives the card itself: a rounded
/// card with a rim (black-gold), a square block with a hard shadow (pixel), paper with a seam (stitch, harvest), a
/// wobbly ink box (sketch). An empty slot is only a dashed outline in the dim colour, so a gap reads as a gap in
/// every skin. `fill` defaults to the card colour, `rim` to the accent (the ink in sketch, where the pen draws).
struct SkinSlotFrame: ViewModifier {
    @Environment(\.skin) private var skin
    private let filled: Bool
    private let fill: Color?
    private let rim: Color?
    private let cornerRadius: CGFloat
    private let lineWidth: CGFloat
    private let seed: UInt64

    init(filled: Bool, fill: Color? = nil, rim: Color? = nil, cornerRadius: CGFloat = 12, lineWidth: CGFloat = 2, seed: UInt64 = 1) {
        self.filled = filled; self.fill = fill; self.rim = rim
        self.cornerRadius = cornerRadius; self.lineWidth = lineWidth; self.seed = seed
    }

    func body(content: Content) -> some View {
        content
            .background(back.accessibilityHidden(true))
            .overlay(edge.allowsHitTesting(false).accessibilityHidden(true))
    }

    private var paper: Color { fill ?? skin.color(\.card) }
    private var edgeColor: Color {
        if !filled { return skin.color(\.dim) }
        return rim ?? (skin.style.button == .sketchBox ? skin.color(\.ink) : skin.color(\.accent))
    }
    private var dash: [CGFloat] { filled ? [] : [5, 4] }

    @ViewBuilder private var back: some View {
        if filled {
            switch skin.style.button {
            case .hex:
                RoundedRectangle(cornerRadius: cornerRadius).fill(paper)
            case .pixelBlock:
                Rectangle().fill(paper).hardShadow(skin.extra(2, or: \.line))
            case .paperStitch:
                RoundedRectangle(cornerRadius: cornerRadius).fill(paper).paperShadow()
            case .sketchBox:
                SketchBoxShape(seed: seed, wobble: 1.6, overshoot: false).fill(paper)
            }
        } else {
            Color.clear
        }
    }

    @ViewBuilder private var edge: some View {
        switch skin.style.button {
        case .hex:
            RoundedRectangle(cornerRadius: cornerRadius).strokeBorder(edgeColor, style: StrokeStyle(lineWidth: lineWidth, dash: dash))
        case .pixelBlock:
            Rectangle().strokeBorder(edgeColor, style: StrokeStyle(lineWidth: lineWidth, dash: dash))
        case .paperStitch:
            if filled {
                ZStack {
                    RoundedRectangle(cornerRadius: cornerRadius).strokeBorder(edgeColor, lineWidth: lineWidth)
                    StitchSeam(color: skin.color(\.dim), cornerRadius: cornerRadius, inset: 5, lineWidth: 1.2)
                }
            } else {
                StitchSeam(color: edgeColor, cornerRadius: cornerRadius, inset: 1, lineWidth: 1.5)
            }
        case .sketchBox:
            SketchBoxShape(seed: seed, wobble: 1.6)
                .stroke(edgeColor, style: StrokeStyle(lineWidth: lineWidth, lineCap: .round, lineJoin: .round, dash: dash))
        }
    }
}

extension View {
    /// A dex slot or card frame in the current skin (see `SkinSlotFrame`).
    func skinSlotFrame(filled: Bool, fill: Color? = nil, rim: Color? = nil, cornerRadius: CGFloat = 12,
                       lineWidth: CGFloat = 2, seed: UInt64 = 1) -> some View {
        modifier(SkinSlotFrame(filled: filled, fill: fill, rim: rim, cornerRadius: cornerRadius, lineWidth: lineWidth, seed: seed))
    }
}

extension Skin {
    /// The outline of this skin's cards and slots, to clip what sits inside one (a character's picture, a card's
    /// decoration): rounded (black-gold, stitch, harvest), square (pixel), the wobbly box (sketch).
    func cardShape(cornerRadius: CGFloat = 12, seed: UInt64 = 1) -> AnyShape {
        switch style.button {
        case .hex, .paperStitch: return AnyShape(RoundedRectangle(cornerRadius: cornerRadius))
        case .pixelBlock: return AnyShape(Rectangle())
        case .sketchBox: return AnyShape(SketchBoxShape(seed: seed, wobble: 1.6, overshoot: false))
        }
    }
}
