import SwiftUI
import UIKit

// The skin kit's form controls: a segmented picker, a text / number field, a switch, a progress or HP bar, a form row,
// a date row, a section, a divider and a heading mark. Like the components in SkinComponents.swift each one reads the
// skin from the environment and switches on `skin.style.button` (harvest shares stitch's paper family), so a screen
// built from them wears every skin without asking which one is on. Whatever can be tapped is at least 44pt tall.

// MARK: - Segmented

/// How a `SkinSegmented` marks the chosen option.
enum SkinSegmentedLook: Equatable {
    /// The chosen segment filled with the skin's strong colour: a page's main switch (買進／賣出, 全部／已入帳).
    case filled
    /// The chosen segment raised in a quiet colour: a switch inside a card.
    case plain
    /// Titles in a row, the chosen one underlined in the skin's way.
    case tabs
}

/// How segments share their row (使用者 2026-12-07: on 圖鑑's tabs the long 「為什麼長這樣」 hugged the left of its
/// pill). Every segment gets the same width, the row's width less the gaps shared equally, whatever its label, and its
/// label is centred in it; a label that does not fit shrinks first, down to `minimumScale`, and only at the
/// accessibility text sizes, when even that is too wide, wraps onto centred lines. It is never cut.
enum SegmentLayout {
    /// Each column's width when `count` columns with `spacing` between them share `width`; never below 0.
    static func columnWidth(_ width: CGFloat, count: Int, spacing: CGFloat) -> CGFloat {
        guard count > 0 else { return 0 }
        return max(0, (width - spacing * CGFloat(count - 1)) / CGFloat(count))
    }

    /// The centre of column `index`, measured from the row's leading edge.
    static func columnCenter(_ index: Int, column: CGFloat, spacing: CGFloat) -> CGFloat {
        CGFloat(index) * (column + spacing) + column / 2
    }

    /// The lines a segment's label may take: one up to the largest standard text size, up to three at the
    /// accessibility sizes, where even shrunk to `minimumScale` a long label would be cut off.
    static func lines(_ typeSize: DynamicTypeSize) -> Int { typeSize.isAccessibilitySize ? 3 : 1 }

    /// The smallest a label shrinks to (`minimumScaleFactor`) before it wraps or, on one line, is cut.
    static let minimumScale: CGFloat = 0.7

    /// The width a one-line label of `natural` width is taken to need when it may shrink: a little more than
    /// `minimumScale` of it, so a label that only just fits shrunk wraps instead of being cut by rounding (the text
    /// shrinks in steps and its glyphs do not scale exactly with the font).
    static func shrunkWidth(_ natural: CGFloat) -> CGFloat { natural * shrunkScale }

    /// `shrunkWidth` as a factor of the natural width.
    static var shrunkScale: CGFloat { minimumScale + 0.05 }
}

extension View {
    /// A segment's label (`SegmentLayout`), centred even when shrunk or wrapped (a `Text` that has shrunk takes its
    /// whole column and draws its lines from the leading edge unless told to centre them, which is what pushed
    /// 「為什麼長這樣」 to the left of its pill). Up to the largest standard size it is one line that shrinks to 70%. At
    /// the accessibility sizes it shrinks first too and wraps only when 70% would still not fit one line: a bare
    /// `lineLimit(3)` would wrap first and shrink only past three lines, leaving 「對戰數」／「值」 where a shrunk
    /// 「對戰數值」 fits.
    @ViewBuilder func segmentLabel(_ typeSize: DynamicTypeSize) -> some View {
        let oneLine = lineLimit(1).minimumScaleFactor(SegmentLayout.minimumScale).multilineTextAlignment(.center)
        let wrapped = lineLimit(SegmentLayout.lines(typeSize)).minimumScaleFactor(SegmentLayout.minimumScale)
            .multilineTextAlignment(.center)
        if SegmentLayout.lines(typeSize) == 1 {
            oneLine
        } else {
            // ViewThatFits takes the first child whose ideal width fits; the one-line label's ideal width is its
            // shrunk width, so it is kept whenever shrinking alone is enough.
            ViewThatFits(in: .horizontal) {
                ShrunkIdealWidth(scale: SegmentLayout.shrunkScale) { oneLine }
                wrapped
            }
        }
    }
}

/// Reports its child's ideal width (asked with no width) scaled by `scale`, and is otherwise the child: lets
/// `ViewThatFits` judge a shrinkable one-line label by the width it needs shrunk, not at full size.
struct ShrunkIdealWidth: Layout {
    var scale: CGFloat

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        guard let child = subviews.first else { return .zero }
        let size = child.sizeThatFits(proposal)
        guard proposal.width == nil else { return size }
        return CGSize(width: size.width * scale, height: size.height)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        for subview in subviews {
            subview.place(at: CGPoint(x: bounds.midX, y: bounds.midY), anchor: .center,
                          proposal: ProposedViewSize(width: bounds.width, height: bounds.height))
        }
    }
}

/// A row of equal columns (`SegmentLayout`), each child centred in its column and offered the row's height, so
/// segments with a stretchy height (`maxHeight: .infinity`) are all as tall as the tallest when one label wraps. Unlike
/// an `HStack` of `maxWidth: .infinity` frames, it never gives a long label a wider share than a short one.
struct EqualWidthRow: Layout {
    var spacing: CGFloat = 0

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        guard !subviews.isEmpty else { return .zero }
        let count = CGFloat(subviews.count)
        let gaps = spacing * (count - 1)
        // Without a width to fill (an ideal size), every column is as wide as the widest child would like.
        let ideal = (subviews.map { $0.sizeThatFits(.unspecified).width }.max() ?? 0) * count + gaps
        let width = proposal.width ?? ideal
        let column = SegmentLayout.columnWidth(width, count: subviews.count, spacing: spacing)
        // Each child at its column's width and its own height; the row is as tall as the tallest of them.
        let sizes = subviews.map { $0.sizeThatFits(ProposedViewSize(width: column, height: nil)) }
        let widest = sizes.map { $0.width }.max() ?? 0
        let tallest = sizes.map { $0.height }.max() ?? 0
        return CGSize(width: max(width, widest * count + gaps), height: tallest)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        let column = SegmentLayout.columnWidth(bounds.width, count: subviews.count, spacing: spacing)
        for (index, subview) in subviews.enumerated() {
            let x = bounds.minX + SegmentLayout.columnCenter(index, column: column, spacing: spacing)
            subview.place(at: CGPoint(x: x, y: bounds.midY), anchor: .center,
                          proposal: ProposedViewSize(width: column, height: bounds.height))
        }
    }
}

/// A segmented picker in the skin's shapes: hexagons (black-gold), blocks with a hard shadow (pixel), sewn paper
/// (stitch, harvest), wobbly ink boxes (sketch). Generic over any `Hashable` selection; `SegmentBar` is the by-index
/// form of it. Its segments share the row equally, labels centred (`SegmentLayout`).
struct SkinSegmented<Value: Hashable>: View {
    @Environment(\.skin) private var skin
    @Environment(\.motionReduced) private var reduceMotion
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @Binding private var selection: Value
    private let options: [Value]
    private let look: SkinSegmentedLook
    private let title: (Value) -> String
    private let icon: ((Value) -> String?)?
    private let identifier: ((Value) -> String)?

    /// `title` names each option; `icon` gives an optional SF Symbol before the name; `identifier` gives each segment
    /// an accessibility identifier (UI tests). Pass `title:` by label when `icon` or `identifier` is passed too.
    init(_ options: [Value], selection: Binding<Value>, look: SkinSegmentedLook = .filled, title: @escaping (Value) -> String,
         icon: ((Value) -> String?)? = nil, identifier: ((Value) -> String)? = nil) {
        self.options = options; _selection = selection; self.look = look; self.title = title
        self.icon = icon; self.identifier = identifier
    }

    var body: some View {
        if look == .tabs { tabs } else { pills }
    }

    private func choose(_ value: Value) {
        guard value != selection else { return }
        withAnimation(reduceMotion ? nil : SkinMotion.of(skin).spring) { selection = value }
    }

    private func segmentText(_ value: Value, name: String, size: CGFloat) -> some View {
        HStack(spacing: 5) {
            if let symbol = icon?(value) { Image(systemName: symbol).font(.caption.bold()) }
            Text(name).skinFont(.title(size)).segmentLabel(dynamicTypeSize)
        }
    }

    // MARK: Pills

    /// Room between the container's edge and the segments: black-gold's pointed ends need more.
    private var inset: CGFloat { skin.style.button == .hex ? 10 : 4 }

    private var pills: some View {
        EqualWidthRow(spacing: 4) {
            ForEach(options.indices, id: \.self) { index in pill(options[index]) }
        }
        .padding(.horizontal, inset)
        .background { container }
    }

    private func pill(_ value: Value) -> some View {
        let on = value == selection
        let name = title(value)
        return Button { choose(value) } label: {
            segmentText(value, name: name, size: 13)
                .foregroundStyle(on ? chosenText : skin.color(\.sub))
                .padding(.horizontal, 8)
                // As tall as the row, so when one label wraps every segment's shape grows with it.
                .frame(maxWidth: .infinity, minHeight: 36, maxHeight: .infinity)
                .background { if on { chosen(seed: SkinSeed.of(name)) } }
                // The visible segment is 36pt; its tap area reaches the container's full 44pt.
                .padding(.vertical, 4)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(name)
        .accessibilityAddTraits(on ? .isSelected : [])
        .modifier(ControlIdentifier(id: identifier?(value)))
    }

    /// The chosen segment's text: on the strong fill, the colour the skin's primary button writes in.
    private var chosenText: Color {
        guard look == .filled else { return skin.color(\.ink) }
        switch skin.style.button {
        case .hex: return skin.color(\.page)
        case .pixelBlock, .sketchBox: return skin.color(\.ink)
        case .paperStitch: return skin.color(\.card)
        }
    }

    /// The chosen segment: the skin's primary button shape when `filled`, a quiet raised piece when `plain`.
    @ViewBuilder private func chosen(seed: UInt64) -> some View {
        let strong = look == .filled
        switch skin.style.button {
        case .hex:
            HexagonShape().fill(strong ? skin.color(\.ink) : skin.color(\.page))
                .overlay(HexagonShape().strokeBorder(skin.color(\.ink), lineWidth: 1.5))
        case .pixelBlock:
            Rectangle().fill(strong ? skin.color(\.accent) : skin.color(\.card))
                .hardShadow(skin.extra(2, or: \.line), offset: 3)
                .overlay(Rectangle().strokeBorder(strong ? skin.color(\.ink) : skin.extra(1, or: \.accent), lineWidth: 2))
        case .paperStitch:
            RoundedRectangle(cornerRadius: 8).fill(strong ? skin.color(\.accent) : skin.color(\.page)).paperShadow()
                .overlay(StitchSeam(color: strong ? skin.color(\.card) : skin.color(\.dim), cornerRadius: 8, inset: 3, lineWidth: 1.2))
        case .sketchBox:
            SketchBoxShape(seed: seed, wobble: 1.6, overshoot: false).fill(strong ? skin.color(\.accent) : skin.color(\.line))
                .overlay(SketchBoxShape(seed: seed, wobble: 1.6)
                    .stroke(skin.color(\.ink), style: StrokeStyle(lineWidth: 2, lineCap: .round, lineJoin: .round)))
        }
    }

    /// The track the segments sit in.
    @ViewBuilder private var container: some View {
        switch skin.style.button {
        case .hex:
            HexagonShape().fill(skin.color(\.card))
                .overlay(HexagonShape().strokeBorder(skin.color(\.dim), lineWidth: 1.5))
        case .pixelBlock:
            Rectangle().fill(skin.color(\.page))
                .overlay(Rectangle().strokeBorder(skin.color(\.dim), lineWidth: 2))
        case .paperStitch:
            RoundedRectangle(cornerRadius: 12).fill(skin.color(\.card)).paperShadow()
                .overlay(StitchSeam(color: skin.color(\.dim), cornerRadius: 12, inset: 2, lineWidth: 1))
        case .sketchBox:
            SketchBoxShape(seed: 41, wobble: 2, overshoot: false).fill(skin.color(\.card))
                .overlay(SketchBoxShape(seed: 41, wobble: 2)
                    .stroke(skin.color(\.ink), style: StrokeStyle(lineWidth: 2, lineCap: .round, lineJoin: .round)))
        }
    }

    // MARK: Tabs

    private var tabs: some View {
        EqualWidthRow(spacing: 0) {
            ForEach(options.indices, id: \.self) { index in tab(options[index]) }
        }
    }

    private func tab(_ value: Value) -> some View {
        let on = value == selection
        let name = title(value)
        return Button { choose(value) } label: {
            VStack(spacing: 6) {
                segmentText(value, name: name, size: 14)
                    .foregroundStyle(on ? skin.color(\.ink) : skin.color(\.sub))
                underline(on, seed: SkinSeed.of(name))
            }
            .frame(maxWidth: .infinity, minHeight: 44)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(name)
        .accessibilityAddTraits(on ? .isSelected : [])
        .modifier(ControlIdentifier(id: identifier?(value)))
    }

    /// The chosen tab's mark: a gold hexagon bar, a pink block, a dashed seam, a pen stroke.
    @ViewBuilder private func underline(_ on: Bool, seed: UInt64) -> some View {
        let accent = on ? skin.color(\.accent) : Color.clear
        switch skin.style.button {
        case .hex:
            HexagonShape(cut: 0.5).fill(accent).frame(width: 28, height: 5)
        case .pixelBlock:
            Rectangle().fill(accent).frame(width: 24, height: 4)
        case .paperStitch:
            HorizontalLineShape().stroke(accent, style: StrokeStyle(lineWidth: 2.5, lineCap: .round, dash: [5, 4]))
                .frame(width: 30, height: 4)
        case .sketchBox:
            SketchLineShape(seed: seed).stroke(on ? skin.color(\.ink) : Color.clear, style: StrokeStyle(lineWidth: 2.2, lineCap: .round))
                .frame(width: 32, height: 5)
        }
    }
}

extension SkinSegmented where Value == Int {
    /// Segments by index, as `SegmentBar` takes them: `titles[i]` names segment i, `icons[i]` is an optional SF Symbol,
    /// and `identifier` gives segment i the accessibility identifier "<identifier>-i".
    init(_ titles: [String], selection: Binding<Int>, look: SkinSegmentedLook = .filled, icons: [String]? = nil,
         identifier: String? = nil) {
        let name: (Int) -> String = { index in titles.indices.contains(index) ? titles[index] : "" }
        let symbol: (Int) -> String? = { index in
            guard let icons, icons.indices.contains(index) else { return nil }
            return icons[index]
        }
        let id: ((Int) -> String)?
        if let identifier { id = { index in "\(identifier)-\(index)" } } else { id = nil }
        self.init(Array(titles.indices), selection: selection, look: look, title: name, icon: symbol, identifier: id)
    }
}

extension SkinSegmented where Value: RawRepresentable, Value.RawValue == String {
    /// Options named by their raw value, e.g. `SkinSegmented(ChartRange.allCases, selection: $range)`; `identifier`
    /// gives each segment the accessibility identifier "<identifier>-<rawValue>".
    init(_ options: [Value], selection: Binding<Value>, look: SkinSegmentedLook = .filled, identifier: String? = nil) {
        let id: ((Value) -> String)?
        if let identifier { id = { value in "\(identifier)-\(value.rawValue)" } } else { id = nil }
        self.init(options, selection: selection, look: look, title: { value in value.rawValue }, icon: nil, identifier: id)
    }
}

/// Sets an accessibility identifier only when there is one, so controls without one are not given an empty id.
private struct ControlIdentifier: ViewModifier {
    let id: String?
    @ViewBuilder func body(content: Content) -> some View {
        if let id { content.accessibilityIdentifier(id) } else { content }
    }
}

// MARK: - Field

/// A text or number field in the skin's shapes: a hexagon outline (black-gold), a dark terminal block with a ">"
/// prompt (pixel), page-coloured paper with a seam (stitch, harvest), a wobbly ink box (sketch). The outline takes the
/// skin's strong colour while typing. Number pads have no return key, so a 「完成」 button rides above the keyboard while
/// this field is being edited (pass `doneBar: false` on a screen that has its own). `unit` is written after the value.
struct SkinField: View {
    @Environment(\.skin) private var skin
    @Binding private var text: String
    private let placeholder: String
    private let unit: String?
    private let keyboard: UIKeyboardType
    private let identifier: String?
    /// The caller's focus, which modifiers on the whole box cannot reach; without one the field keeps its own.
    private let focus: FocusState<Bool>.Binding?
    private let doneBar: Bool
    @FocusState private var ownFocus: Bool

    init(_ placeholder: String, text: Binding<String>, unit: String? = nil, keyboard: UIKeyboardType = .default,
         identifier: String? = nil, focus: FocusState<Bool>.Binding? = nil, doneBar: Bool = true) {
        self.placeholder = placeholder; _text = text; self.unit = unit; self.keyboard = keyboard
        self.identifier = identifier; self.focus = focus; self.doneBar = doneBar
    }

    private var isPixel: Bool { skin.style.button == .pixelBlock }
    private var isFocused: Bool { focus?.wrappedValue ?? ownFocus }

    var body: some View {
        chrome(row)
            .modifier(KeyboardDoneBar(enabled: doneBar, visible: isFocused, done: { endEditing() }))
    }

    private var row: some View {
        HStack(spacing: 8) {
            if isPixel {
                Text(">").skinFont(.body(14)).foregroundStyle(skin.color(\.dim)).accessibilityHidden(true)
            }
            input
                .skinFont(.body(isPixel ? 14 : 15))
                .monospacedDigit()
                .foregroundStyle(skin.color(\.ink))
                .tint(skin.color(\.accent))
                .keyboardType(keyboard)
            if let unit, !unit.isEmpty {
                Text(unit).skinFont(.body(12)).foregroundStyle(skin.color(\.sub)).fixedSize()
            }
        }
        .frame(minHeight: 44)
    }

    @ViewBuilder private var input: some View {
        // As UnitField did: the placeholder doubles as the identifier when none is given.
        let field = TextField("", text: $text, prompt: Text(placeholder).foregroundStyle(skin.color(\.dim)))
            .accessibilityIdentifier(identifier ?? placeholder)
        if let focus { field.focused(focus) } else { field.focused($ownFocus) }
    }

    @ViewBuilder private func chrome<V: View>(_ content: V) -> some View {
        switch skin.style.button {
        case .hex:
            content.padding(.horizontal, 22)
                .background(HexagonShape().fill(skin.color(\.page)))
                .overlay(HexagonShape().strokeBorder(isFocused ? skin.color(\.accent) : skin.color(\.ink), lineWidth: 2).allowsHitTesting(false))
        case .pixelBlock:
            content.padding(.horizontal, 12)
                .background(Rectangle().fill(skin.extra(2, or: \.card)))
                .overlay(Rectangle().strokeBorder(isFocused ? skin.color(\.accent) : skin.extra(1, or: \.accent), lineWidth: 2).allowsHitTesting(false))
        case .paperStitch:
            content.padding(.horizontal, 16)
                .background(RoundedRectangle(cornerRadius: 10).fill(skin.color(\.page)))
                .overlay(StitchSeam(color: isFocused ? skin.color(\.accent) : skin.extra(0, or: \.ink), cornerRadius: 10, inset: 4, lineWidth: 1.5)
                    .allowsHitTesting(false))
        case .sketchBox:
            // Yellow would vanish on the white sheet: the pen line only thickens while typing.
            content.padding(.horizontal, 14)
                .background(SketchBoxShape(seed: 33, wobble: 1.8, overshoot: false).fill(skin.color(\.page)))
                .overlay(SketchBoxShape(seed: 33, wobble: 1.8)
                    .stroke(skin.color(\.ink), style: StrokeStyle(lineWidth: isFocused ? 2.6 : 2, lineCap: .round, lineJoin: .round))
                    .allowsHitTesting(false))
        }
    }

    private func endEditing() {
        ownFocus = false
        // Also ends a caller-focused field; SwiftUI then clears the caller's focus state itself.
        UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
    }
}

/// The 「完成」 button above the keyboard. Only the field being edited fills it, so a form of several fields shows one.
private struct KeyboardDoneBar: ViewModifier {
    let enabled: Bool
    let visible: Bool
    let done: () -> Void
    @ViewBuilder func body(content: Content) -> some View {
        if enabled {
            content.toolbar {
                ToolbarItemGroup(placement: .keyboard) {
                    if visible {
                        Spacer()
                        Button("完成", action: done).accessibilityIdentifier("keyboard-done")
                    }
                }
            }
        } else {
            content
        }
    }
}

// MARK: - Switch

/// A switch in the skin's shapes for `Toggle`: `Toggle("音效", isOn: $on).toggleStyle(.skin)`. The label sits on the
/// left in the skin's body font and the switch on the right; the whole row (at least 44pt) toggles. VoiceOver and UI
/// tests still meet a standard switch (`app.switches[...]`). `showsLabel: false` draws the switch alone, where a row
/// already names it; the label is still what VoiceOver reads.
struct SkinToggleStyle: ToggleStyle {
    var showsLabel = true
    func makeBody(configuration: Configuration) -> some View {
        SkinToggleRow(configuration: configuration, showsLabel: showsLabel)
    }
}

extension ToggleStyle where Self == SkinToggleStyle {
    /// The skin's switch: `.toggleStyle(.skin)`.
    static var skin: SkinToggleStyle { SkinToggleStyle() }
}

private struct SkinToggleRow: View {
    @Environment(\.skin) private var skin
    @Environment(\.isEnabled) private var enabled
    @Environment(\.motionReduced) private var reduceMotion
    let configuration: ToggleStyleConfiguration
    let showsLabel: Bool

    var body: some View {
        Button { flip() } label: {
            HStack(spacing: 12) {
                if showsLabel {
                    configuration.label
                        .skinFont(.body(15))
                        .foregroundStyle(skin.color(\.ink))
                        .frame(maxWidth: .infinity, alignment: .leading)
                }
                SkinSwitchFace(on: configuration.isOn)
            }
            .frame(minHeight: 44)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .opacity(enabled ? 1 : 0.4)
        // A standard switch for VoiceOver and UI tests (the system style, or this style would draw itself again).
        .accessibilityRepresentation {
            Toggle(isOn: binding) { configuration.label }
                .toggleStyle(.switch)
        }
    }

    private var binding: Binding<Bool> {
        Binding(get: { configuration.isOn }, set: { configuration.isOn = $0 })
    }

    private func flip() {
        withAnimation(reduceMotion ? nil : SkinMotion.of(skin).spring) { configuration.isOn.toggle() }
    }
}

/// The switch's face: its track and knob in the skin's shapes, the knob sliding with the skin's spring. A hexagon with
/// a hexagon knob (black-gold), a framed block with a square knob (pixel), a sewn capsule with a paper knob (stitch,
/// harvest), a pen box with an inked dot (sketch). On, the track takes the skin's strong colour.
struct SkinSwitchFace: View {
    @Environment(\.skin) private var skin
    @Environment(\.motionReduced) private var reduceMotion
    let on: Bool
    static let width: CGFloat = 52
    static let height: CGFloat = 30

    var body: some View {
        ZStack(alignment: on ? .trailing : .leading) {
            track
            knob.padding(4)
        }
        .frame(width: Self.width, height: Self.height)
        .animation(reduceMotion ? nil : SkinMotion.of(skin).spring, value: on)
        .accessibilityHidden(true)
    }

    @ViewBuilder private var track: some View {
        switch skin.style.button {
        case .hex:
            HexagonShape(cut: 0.5).fill(on ? skin.color(\.accent) : skin.color(\.page))
                .overlay(HexagonShape(cut: 0.5).strokeBorder(on ? skin.color(\.accent) : skin.color(\.dim), lineWidth: 1.5))
        case .pixelBlock:
            Rectangle().fill(on ? skin.color(\.accent) : skin.extra(2, or: \.card))
                .overlay(Rectangle().strokeBorder(skin.color(\.ink), lineWidth: 2))
        case .paperStitch:
            Capsule().fill(on ? skin.color(\.accent) : skin.color(\.line)).paperShadow()
                .overlay(StitchSeam(color: on ? skin.color(\.card) : skin.color(\.dim), cornerRadius: Self.height / 2, inset: 3, lineWidth: 1.2))
        case .sketchBox:
            SketchBoxShape(seed: 17, wobble: 1.4, overshoot: false).fill(on ? skin.color(\.accent) : Color.clear)
                .overlay(SketchBoxShape(seed: 17, wobble: 1.4)
                    .stroke(skin.color(\.ink), style: StrokeStyle(lineWidth: 2, lineCap: .round, lineJoin: .round)))
        }
    }

    @ViewBuilder private var knob: some View {
        let side = Self.height - 8
        switch skin.style.button {
        case .hex:
            HexagonShape(cut: 0.5).fill(on ? skin.color(\.page) : skin.color(\.dim)).frame(width: side, height: side)
        case .pixelBlock:
            Rectangle().fill(skin.color(\.ink)).frame(width: side, height: side)
        case .paperStitch:
            Circle().fill(skin.color(\.card)).paperShadow(x: 1, y: 2).frame(width: side, height: side)
        case .sketchBox:
            SketchCircleShape(seed: on ? 23 : 24).fill(on ? skin.color(\.ink) : skin.color(\.dim)).frame(width: side, height: side)
        }
    }
}

// MARK: - Bar

/// A progress or HP bar in the skin's style: a hexagon bar (black-gold), stepped blocks (pixel), sewn paper (stitch,
/// harvest), a pen outline coloured in (sketch). `value` runs 0…1 (clamped; not-a-number counts as 0); `tint` fills
/// it, the skin's accent by default. It draws an amount, never a judgement: give it no colour that means good or bad.
struct SkinBar: View {
    @Environment(\.skin) private var skin
    @Environment(\.motionReduced) private var reduceMotion
    private let value: Double
    private let tint: Color?
    private let height: CGFloat
    private let label: String

    /// `label` is what VoiceOver calls the bar (e.g. 「體力」); it reads the value as a percentage.
    init(value: Double, tint: Color? = nil, height: CGFloat = 12, label: String = "進度") {
        self.value = value; self.tint = tint; self.height = height; self.label = label
    }

    /// `value` as drawn: clamped to 0…1, not-a-number as 0.
    static func fraction(_ value: Double) -> Double { value.isFinite ? min(max(value, 0), 1) : 0 }

    /// How many of `count` pixel blocks are lit: none only at 0 and all only at 1, so a sliver still shows and a nearly
    /// full bar never looks full.
    static func blocks(_ value: Double, of count: Int) -> Int {
        guard count > 0 else { return 0 }
        let f = fraction(value)
        if f <= 0 { return 0 }
        if f >= 1 { return count }
        return min(count - 1, max(1, Int((f * Double(count)).rounded())))
    }

    var body: some View {
        let f = Self.fraction(value)
        bar(CGFloat(f), color: tint ?? skin.color(\.accent))
            .frame(height: height)
            .frame(maxWidth: .infinity)
            .animation(reduceMotion ? nil : SkinMotion.of(skin).spring, value: f)
            .accessibilityElement()
            .accessibilityLabel(label)
            .accessibilityValue("\(Int((f * 100).rounded()))%")
    }

    @ViewBuilder private func bar(_ fill: CGFloat, color: Color) -> some View {
        switch skin.style.button {
        case .hex:
            GeometryReader { g in
                ZStack(alignment: .leading) {
                    skin.color(\.line)
                    color.frame(width: g.size.width * fill)
                }
            }
            .clipShape(HexagonShape(cut: 0.5))
        case .pixelBlock:
            GeometryReader { g in pixelBlocks(width: g.size.width, fill: fill, color: color) }
        case .paperStitch:
            GeometryReader { g in
                ZStack(alignment: .leading) {
                    skin.color(\.line)
                    color.frame(width: g.size.width * fill)
                }
            }
            .clipShape(Capsule())
            .overlay {
                // Too thin a bar has no room for a seam.
                if height >= 10 {
                    StitchSeam(color: skin.color(\.card).opacity(0.85), cornerRadius: height / 2, inset: 2.5, lineWidth: 1)
                }
            }
            .paperShadow(x: 1, y: 2)
        case .sketchBox:
            GeometryReader { g in
                ZStack(alignment: .leading) {
                    skin.color(\.card)
                    color.frame(width: g.size.width * fill)
                }
            }
            .clipShape(SketchBoxShape(seed: 29, wobble: 1.2, overshoot: false))
            .overlay(SketchBoxShape(seed: 29, wobble: 1.2)
                .stroke(skin.color(\.ink), style: StrokeStyle(lineWidth: 1.8, lineCap: .round, lineJoin: .round)))
        }
    }

    /// Pixel: square blocks inside a 2pt frame, lit from the left in whole steps.
    private func pixelBlocks(width: CGFloat, fill: CGFloat, color: Color) -> some View {
        let side = max(3, height - 6)
        let count = max(1, Int((width - 4) / (side + 2)))
        let lit = Self.blocks(Double(fill), of: count)
        return HStack(spacing: 2) {
            ForEach(0..<count, id: \.self) { index in
                Rectangle().fill(index < lit ? color : skin.color(\.line))
            }
        }
        .padding(3)
        .frame(width: width, height: height)
        .background(Rectangle().fill(skin.extra(2, or: \.card)))
        .overlay(Rectangle().strokeBorder(skin.color(\.ink), lineWidth: 2))
    }
}

// MARK: - Rows, sections and marks

/// One line of a form: a title (and an optional note under it) on the left, any control on the right, at least 44pt.
/// The title keeps the room it needs; the control takes the rest, pushed to the right.
struct SkinFormRow<Trailing: View>: View {
    @Environment(\.skin) private var skin
    private let title: String
    private let subtitle: String?
    private let trailing: Trailing

    init(_ title: String, subtitle: String? = nil, @ViewBuilder trailing: () -> Trailing) {
        self.title = title; self.subtitle = subtitle; self.trailing = trailing()
    }

    var body: some View {
        HStack(spacing: 12) {
            VStack(alignment: .leading, spacing: 3) {
                Text(title).skinFont(.body(15)).foregroundStyle(skin.color(\.ink))
                    .fixedSize(horizontal: false, vertical: true)
                if let subtitle {
                    Text(subtitle).skinFont(.body(11)).foregroundStyle(skin.color(\.sub))
                        .fixedSize(horizontal: false, vertical: true)
                }
            }
            .layoutPriority(1)
            trailing.frame(maxWidth: .infinity, alignment: .trailing)
        }
        .padding(.vertical, 6)
        .frame(minHeight: 44)
        .accessibilityElement(children: .contain)
    }
}

/// A date (or time) row: the title, and the value on a chip in the skin's shapes. Tapping the chip opens the calendar
/// (or the time wheel) under the row in the skin's accent; tapping it again closes it. `earliest` / `latest` bound the
/// choice (e.g. `latest: Date()` for a trade that already happened).
struct SkinDateRow: View {
    @Environment(\.skin) private var skin
    @Environment(\.motionReduced) private var reduceMotion
    @Binding private var selection: Date
    private let title: String
    private let earliest: Date?
    private let latest: Date?
    private let time: Bool
    private let identifier: String?
    @State private var open = false

    /// `time: true` picks a time of day instead of a date. `identifier` goes on the chip (UI tests).
    init(_ title: String, selection: Binding<Date>, earliest: Date? = nil, latest: Date? = nil, time: Bool = false,
         identifier: String? = nil) {
        self.title = title; _selection = selection; self.earliest = earliest; self.latest = latest; self.time = time
        self.identifier = identifier
    }

    /// The value as the chip shows it, in the phone's time zone like the picker: "2026/12/06", or "09:30" for a time.
    static func text(_ date: Date, time: Bool, timeZone: TimeZone = .current) -> String {
        let format = DateFormatter()
        format.locale = Locale(identifier: "en_US_POSIX")
        format.calendar = Calendar(identifier: .gregorian)
        format.timeZone = timeZone
        format.dateFormat = time ? "HH:mm" : "yyyy/MM/dd"
        return format.string(from: date)
    }

    var body: some View {
        let shown = Self.text(selection, time: time)
        VStack(alignment: .leading, spacing: 8) {
            SkinFormRow(title) {
                SkinChip(shown, selected: open) { toggle() }
                    .accessibilityLabel("\(title)：\(shown)")
                    .modifier(ControlIdentifier(id: identifier))
            }
            if open {
                picker
                    .tint(skin.color(\.accent))
                    .transition(.opacity)
            }
        }
    }

    @ViewBuilder private var picker: some View {
        let low = earliest ?? Date.distantPast
        let high = latest ?? Date.distantFuture
        let range = min(low, high)...max(low, high)
        if time {
            DatePicker(title, selection: $selection, in: range, displayedComponents: .hourAndMinute)
                .datePickerStyle(.wheel)
                .labelsHidden()
                .frame(maxWidth: .infinity)
        } else {
            DatePicker(title, selection: $selection, in: range, displayedComponents: .date)
                .datePickerStyle(.graphical)
                .labelsHidden()
        }
    }

    private func toggle() {
        withAnimation(reduceMotion ? nil : Animation.easeInOut(duration: 0.2)) { open.toggle() }
    }
}

/// A form section: an optional heading (`SectionHeading`), the rows on the skin's card, and an optional note under it.
/// Put `SkinDivider()` between rows.
struct SkinSection<Content: View>: View {
    @Environment(\.skin) private var skin
    private let title: String?
    private let subtitle: String?
    private let footer: String?
    private let content: Content

    init(_ title: String? = nil, subtitle: String? = nil, footer: String? = nil, @ViewBuilder content: () -> Content) {
        self.title = title; self.subtitle = subtitle; self.footer = footer; self.content = content()
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            if let title { SectionHeading(title: title, subtitle: subtitle) }
            SkinCard { VStack(alignment: .leading, spacing: 0) { content } }
            if let footer {
                Text(footer).skinFont(.body(11)).foregroundStyle(skin.color(\.sub))
                    .fixedSize(horizontal: false, vertical: true)
                    .padding(.horizontal, 4)
            }
        }
    }
}

/// The line between a section's rows: a hairline (black-gold), dashed blocks (pixel), a seam (stitch, harvest), a
/// pen stroke (sketch). `seed` varies the pen stroke between dividers.
struct SkinDivider: View {
    @Environment(\.skin) private var skin
    private let seed: UInt64
    init(seed: UInt64 = 1) { self.seed = seed }

    var body: some View {
        line
            .frame(height: 4)
            .frame(maxWidth: .infinity)
            .accessibilityHidden(true)
    }

    @ViewBuilder private var line: some View {
        switch skin.style.button {
        case .hex:
            Rectangle().fill(skin.color(\.line)).frame(height: 1)
        case .pixelBlock:
            HorizontalLineShape().stroke(skin.color(\.dim), style: StrokeStyle(lineWidth: 2, dash: [4, 4]))
        case .paperStitch:
            HorizontalLineShape().stroke(skin.color(\.dim), style: StrokeStyle(lineWidth: 1.2, lineCap: .round, dash: [6, 5]))
        case .sketchBox:
            SketchLineShape(seed: seed).stroke(skin.color(\.dim), style: StrokeStyle(lineWidth: 1.5, lineCap: .round))
        }
    }
}

/// The small mark before a section title: a gold hexagon (black-gold), a pink block with a yellow shadow (pixel), a
/// cross-stitch (stitch, harvest), a hand-drawn dot (sketch). Decorative.
struct SkinHeadingMark: View {
    @Environment(\.skin) private var skin
    var body: some View {
        mark.accessibilityHidden(true)
    }

    @ViewBuilder private var mark: some View {
        let accent = skin.color(\.accent)
        switch skin.style.button {
        case .hex:
            HexagonShape(cut: 0.5).fill(accent).frame(width: 14, height: 10)
        case .pixelBlock:
            Rectangle().fill(accent).frame(width: 8, height: 8).hardShadow(skin.extra(0, or: \.ink), offset: 2)
        case .paperStitch:
            CrossStitchShape().stroke(accent, style: StrokeStyle(lineWidth: 2.5, lineCap: .round)).frame(width: 10, height: 10)
        case .sketchBox:
            SketchCircleShape(seed: 13).fill(accent)
                .overlay(SketchCircleShape(seed: 13).stroke(skin.color(\.ink), style: StrokeStyle(lineWidth: 1.6, lineCap: .round)))
                .frame(width: 12, height: 12)
        }
    }
}
