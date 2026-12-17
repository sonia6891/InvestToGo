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
        // Split into typed steps so the type checker does not time out on one long CGFloat expression.
        let degrees: CGFloat = CGFloat(index) * 90.0 - 90.0
        let angle: CGFloat = degrees * CGFloat.pi / 180.0
        let half: CGFloat = side / 2.0
        let x: CGFloat = half + radius * cos(angle)
        let y: CGFloat = half + radius * sin(angle)
        return CGPoint(x: x, y: y)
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
            let degrees: CGFloat = CGFloat(index) * 90.0
            let start: CGFloat = (degrees - 90.0) * CGFloat.pi / 180.0 + gap
            let end: CGFloat = degrees * CGFloat.pi / 180.0 - gap
            // Increasing angles run clockwise on screen (y grows downwards).
            path.addArc(center: center, radius: radius, startAngle: Angle(radians: Double(start)),
                        endAngle: Angle(radians: Double(end)), clockwise: false)
            let tip: CGPoint = Self.point(from: center, length: radius, angle: end)
            // The direction of travel at the tip: the tangent, a quarter turn on from the radius.
            let heading: CGFloat = end + CGFloat.pi / 2.0
            path.move(to: Self.point(from: tip, length: -head, angle: heading - 0.5))
            path.addLine(to: tip)
            path.addLine(to: Self.point(from: tip, length: -head, angle: heading + 0.5))
        }
        return path
    }

    /// `origin` moved `length` along `angle`; typed steps keep the type checker fast.
    nonisolated private static func point(from origin: CGPoint, length: CGFloat, angle: CGFloat) -> CGPoint {
        let x: CGFloat = origin.x + length * cos(angle)
        let y: CGFloat = origin.y + length * sin(angle)
        return CGPoint(x: x, y: y)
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

/// 怎麼玩 (使用者 2026-12-07: 對戰我該怎麼玩？): the whole game on one page, in the order a player meets it, then the
/// 相剋輪. Opens by itself the first time 對戰 is opened, and from 「怎麼玩」 on 對戰首頁 any time. The numbers are
/// `Battle`'s own, so the page and the game cannot drift apart.
struct BattleHowToSheet: View {
    @Environment(\.dismiss) private var dismiss
    @Environment(\.skin) private var skin

    init() {}

    /// One step a line, each under 30 characters.
    static let steps: [String] = [
        "打開任一檔 ETF 的介紹頁，就收集到牠的卡，不用買",
        "集滿 \(Battle.deckSize) 張卡，就能組牌組、發挑戰碼給朋友",
        "排好出場順序：第 1 張打第 1 回合，以此類推",
        "先贏 \(Battle.winsNeeded) 回合的一方獲勝",
        "速度快的先打，雙方輪流攻擊，每張最多打 5 下",
        "打倒對方，或打完時體力剩得比較多，就贏這回合",
        "系列會相剋：剋到對方傷害 ×1.5，被剋 ×0.75",
        "用訓練點幫卡升級，Lv5 招式變強，Lv10 再選一項",
        "贏一場 +\(Battle.winCoins) 金幣（每天前 \(Battle.paidWinsPerDay) 勝），每天前 \(Battle.trainedBattlesPerDay) 場 +1 訓練點",
    ]

    var body: some View {
        NavigationStack {
            Page {
                SkinCard {
                    VStack(alignment: .leading, spacing: 10) {
                        ForEach(Self.steps.indices, id: \.self) { i in
                            HStack(alignment: .firstTextBaseline, spacing: 10) {
                                Text("\(i + 1)").skinFont(.mono(13)).foregroundStyle(skin.color(\.accent))
                                    .frame(minWidth: 18, alignment: .trailing)
                                Text(Self.steps[i]).skinFont(.body(15)).fixedSize(horizontal: false, vertical: true)
                            }
                            .accessibilityElement(children: .combine)
                        }
                    }
                }
                .accessibilityIdentifier("battle-how-to")
                Text("相剋輪").skinFont(.title(16)).skinForeground(\.ink).accessibilityAddTraits(.isHeader)
                TypeWheelView()
                Button { dismiss() } label: { Text("知道了") }
                    .buttonStyle(SkinButtonStyle(primary: true, seed: SkinSeed.of("知道了"), stretch: true))
                    .accessibilityIdentifier("battle-how-to-close")
            }
            .navigationTitle("怎麼玩對戰").navigationBarTitleDisplayMode(.inline)
            .toolbarBackground(.hidden, for: .navigationBar)
        }
        .presentationDetents([.large])
        .silencesScrollTop()
    }
}
