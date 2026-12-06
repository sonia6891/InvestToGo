import SwiftUI

/// 相剋輪: the four series round a circle, each arrow pointing at the series it beats (市值型 → 主題 → 高股息 → 債券 →
/// 市值型). A game rule only, and the words under it say so.
struct TypeWheelView: View {
    @Environment(\.skin) private var skin

    init() {}

    /// Clockwise from the top; each one beats the next (`DexSeries.counters`). Nonisolated so the tests can read it.
    nonisolated static let order: [DexSeries] = [.marketCap, .theme, .highDividend, .bond]
    static let side: CGFloat = 250

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            wheel
                .frame(width: Self.side, height: Self.side)
                .frame(maxWidth: .infinity)
            Text(BattleText.wheel)
                .skinFont(.body(14))
                .foregroundStyle(skin.color(\.ink))
                .fixedSize(horizontal: false, vertical: true)
            BattleDisclaimer()
        }
    }

    private var wheel: some View {
        ZStack {
            WheelArrows(radius: Self.radius)
                .stroke(skin.color(\.sub), style: StrokeStyle(lineWidth: 2.5, lineCap: .round, lineJoin: .round))
            ForEach(0..<Self.order.count, id: \.self) { index in
                node(Self.order[index]).position(Self.spot(index))
            }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(Self.spoken)
        .accessibilityIdentifier("type-wheel")
    }

    private func node(_ series: DexSeries) -> some View {
        VStack(spacing: 3) {
            ZStack {
                RegularHexagonShape().fill(Color(rgb: series.hue))
                SkinImage(DexCard.art(series)).frame(width: 24, height: 24)
            }
            .frame(width: 46, height: 46)
            Text(series.rawValue).skinFont(.title(12)).foregroundStyle(skin.color(\.ink))
        }
    }

    /// Where the node centres sit from the wheel's centre.
    static let radius: CGFloat = side / 2 - 40

    /// Node `index`'s centre: the top first, then clockwise.
    static func spot(_ index: Int) -> CGPoint {
        let angle = (CGFloat(index) * 90 - 90) * .pi / 180
        return CGPoint(x: side / 2 + radius * cos(angle), y: side / 2 + radius * sin(angle))
    }

    /// 「市值型剋主題，主題剋高股息，高股息剋債券，債券剋市值型」 for VoiceOver.
    static var spoken: String {
        "相剋輪：" + order.map { "\($0.rawValue)剋\($0.counters.rawValue)" }.joined(separator: "，")
    }
}

/// The four arrows round the wheel, each from one node to the next clockwise, clear of the nodes.
private struct WheelArrows: Shape {
    let radius: CGFloat

    func path(in rect: CGRect) -> Path {
        let center = CGPoint(x: rect.midX, y: rect.midY)
        let gap: CGFloat = 0.45
        let head: CGFloat = 9
        var path = Path()
        for index in 0..<4 {
            let start = (CGFloat(index) * 90 - 90) * .pi / 180 + gap
            let end = (CGFloat(index) * 90) * .pi / 180 - gap
            // Increasing angles run clockwise on screen (y grows downwards).
            path.addArc(center: center, radius: radius, startAngle: Angle(radians: Double(start)),
                        endAngle: Angle(radians: Double(end)), clockwise: false)
            let tip = CGPoint(x: center.x + radius * cos(end), y: center.y + radius * sin(end))
            // The direction of travel at the tip: the tangent, a quarter turn on from the radius.
            let heading = end + .pi / 2
            path.move(to: CGPoint(x: tip.x - head * cos(heading - 0.5), y: tip.y - head * sin(heading - 0.5)))
            path.addLine(to: tip)
            path.addLine(to: CGPoint(x: tip.x - head * cos(heading + 0.5), y: tip.y - head * sin(heading + 0.5)))
        }
        return path
    }
}

/// The wheel on its own sheet, from 對戰首頁's 「相剋輪」.
struct TypeWheelSheet: View {
    @Environment(\.dismiss) private var dismiss

    init() {}

    var body: some View {
        NavigationStack {
            Page {
                TypeWheelView()
                Button { dismiss() } label: { Text("知道了") }
                    .buttonStyle(SkinButtonStyle(primary: true, seed: SkinSeed.of("知道了"), stretch: true))
                    .accessibilityIdentifier("type-wheel-close")
            }
            .navigationTitle("相剋輪").navigationBarTitleDisplayMode(.inline)
            .toolbarBackground(.hidden, for: .navigationBar)
        }
        .presentationDetents([.large])
        .silencesScrollTop()
    }
}
