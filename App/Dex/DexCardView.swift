import SwiftUI

/// ETF 圖鑑卡 (spec 5.6): the collectible card (`DexCard`); under it the series' collection progress, 「PK 比一比」 and 「加入口袋」.
/// Swiping left or right (or the ‹ › buttons) moves through the collected cards; with Reduce Motion cards fade.
struct DexCardView: View {
    let symbol: String
    @EnvironmentObject private var store: PortfolioStore
    @Environment(\.skin) private var skin
    @Environment(\.motionReduced) private var reduceMotion
    @Environment(\.lobbyNavigation) private var navigation
    /// The card on screen once the user has swiped; nil shows `symbol`.
    @State private var swiped: String?
    @State private var forward = true
    /// The catalogue's facts and unique funds, built once when the screen appears (they rank the whole catalogue, so
    /// they are not rebuilt on every swipe).
    @State private var ranking: (facts: DexFacts, funds: [Fund])?

    var body: some View {
        let current = swiped ?? symbol
        let deck = store.dexDeck(opened: symbol, showing: current)
        let fund = store.dexFund(current)
        let series = DexSeries.of(fund)
        let funds = ranking?.funds ?? []
        let progress = (store.data.game ?? GameState()).seriesProgress(series, funds: funds)
        Page {
            ZStack {
                if let ranking {
                    DexCard(fund: fund, facts: ranking.facts, among: ranking.funds,
                            held: store.data.holdings.contains { $0.symbol == fund.id },
                            growth: store.monsterGrowth(for: fund.id))
                        .id(current)
                        .transition(transition)
                }
            }
            .frame(maxWidth: .infinity, minHeight: 200)
            .simultaneousGesture(DragGesture(minimumDistance: 30).onEnded { value in
                let dx = value.translation.width
                guard abs(dx) > 60, abs(dx) > abs(value.translation.height) else { return }
                move(dx < 0 ? 1 : -1, in: deck, from: current)
            })
            .accessibilityAction(named: "下一張") { move(1, in: deck, from: current) }
            .accessibilityAction(named: "上一張") { move(-1, in: deck, from: current) }
            growthSection(store.monsterGrowth(for: current))
            pager(deck: deck, current: current)
            NavigationLink(value: AppRoute.dexBook) {
                Text("\(series.rawValue)系列　已收集 \(progress.got) / \(progress.total)　›")
                    .skinFont(.mono(12)).skinForeground(\.sub)
                    .frame(maxWidth: .infinity, minHeight: 44)
            }
            .buttonStyle(.plain)
            .accessibilityHint("打開圖鑑收藏冊")
            .accessibilityIdentifier("dex-open-book")
            HStack(spacing: 12) {
                Button("PK 比一比") {
                    do { try store.appendToComparison(current); navigation.push(.comparison) } catch { store.message = error.localizedDescription }
                }
                .buttonStyle(SkinButtonStyle(primary: false, horizontal: 20, seed: SkinSeed.of("PK 比一比")))
                NavigationLink(value: AppRoute.holdingForm(id: nil, symbol: current)) { Text("加入口袋") }
                    .buttonStyle(SkinButtonStyle(primary: true, horizontal: 24, seed: SkinSeed.of("加入口袋")))
            }
            .frame(maxWidth: .infinity)
            Text(Self.footnote(DexSnapshot.bundled))
                .skinFont(.body(11)).skinForeground(\.sub)
                .accessibilityIdentifier("dex-footnote")
        }
        .task { if ranking == nil { ranking = (store.dexFacts(), store.dexFunds) } }
        .navigationTitle("ETF 圖鑑").navigationBarTitleDisplayMode(.inline)
        .toolbarBackground(.hidden, for: .navigationBar)
    }

    /// How the bars are made and where the numbers come from (spec G5: facts only).
    static func footnote(_ snapshot: DexSnapshot?) -> String {
        let data = snapshot.map { "規模、殖利率（近一年配息 ÷ 收盤價）與波動（近一年每日漲跌的年化標準差）取自證交所與櫃買中心公開資料，截至 \($0.asOf)。" } ?? ""
        return "能力條把官方數據換算成 1–10 格：費用越低、上市越久、規模越大、殖利率越高、波動越大，格數越多；規模與上市時間在全部 ETF 裡排，殖利率與波動在同類型裡排。"
            + data + "缺資料顯示「—」。只描述事實，不是評分或推薦。"
    }

    private var transition: AnyTransition {
        guard !reduceMotion else { return .opacity }
        return .asymmetric(insertion: .move(edge: forward ? .trailing : .leading).combined(with: .opacity),
                           removal: .move(edge: forward ? .leading : .trailing).combined(with: .opacity))
    }

    /// 成長階段與往下一階的進度（企劃 1）：階段由這支 ETF 的真實持股決定，進化就是資產長大的樣子。
    private func growthSection(_ growth: MonsterGrowth.Progress) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(spacing: 6) {
                Text("成長階段").skinFont(.title(12)).skinForeground(\.sub)
                Text(growth.stage.label).skinFont(.title(12)).skinForeground(\.ink)
                if let next = growth.next {
                    Text("→ \(next.label)").skinFont(.body(12)).skinForeground(\.sub)
                }
            }
            if let next = growth.next {
                growthBar(growth.fraction)
                Text(Self.growthHint(growth, next: next)).skinFont(.body(12)).skinForeground(\.sub)
                    .fixedSize(horizontal: false, vertical: true)
            } else {
                Text("已是完全體：這隻怪獸被你存到最大了。").skinFont(.body(12)).skinForeground(\.sub)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("dex-growth")
    }

    private func growthBar(_ fraction: Double) -> some View {
        GeometryReader { proxy in
            ZStack(alignment: .leading) {
                Capsule().fill(skin.color(\.line))
                Capsule().fill(skin.color(\.accent))
                    .frame(width: fraction > 0 ? max(6, proxy.size.width * CGFloat(min(1, fraction))) : 0)
            }
        }
        .frame(height: 6)
        .accessibilityHidden(true)
    }

    /// 「再存多少進化」的一句話：把還差的路都講出來，使用者自己挑走哪條（存股數、市值或領息）。
    static func growthHint(_ growth: MonsterGrowth.Progress, next: MonsterStage) -> String {
        if growth.stage == .unheld { return "買進第一股，這隻怪獸就會醒來，跟著你一起存。" }
        var paths: [String] = []
        if growth.sharesShortfall > 0 { paths.append("再存 \(decimal(growth.sharesShortfall)) 股湊滿一張") }
        if growth.valueShortfall > 0 { paths.append("市值再累積約 \(money(growth.valueShortfall)) 元") }
        if growth.dividendsShortfall > 0 { paths.append("再領約 \(money(growth.dividendsShortfall)) 元配息") }
        guard !paths.isEmpty else { return "就差一點點了。" }
        return paths.joined(separator: "，或") + "，就進化成\(next.label)。"
    }

    private func move(_ step: Int, in deck: [String], from current: String) {
        guard let i = deck.firstIndex(of: current), deck.indices.contains(i + step) else { return }
        forward = step > 0
        withAnimation(reduceMotion ? .easeInOut(duration: 0.25) : .snappy(duration: 0.3)) { swiped = deck[i + step] }
    }

    private func pager(deck: [String], current: String) -> some View {
        let index = deck.firstIndex(of: current) ?? 0
        return HStack(spacing: 16) {
            pageButton("‹", label: "上一張", enabled: index > 0) { move(-1, in: deck, from: current) }
            Text("\(index + 1) / \(deck.count)").skinFont(.mono(12)).skinForeground(\.sub)
                .accessibilityLabel("第 \(index + 1) 張，共 \(deck.count) 張")
            pageButton("›", label: "下一張", enabled: index < deck.count - 1) { move(1, in: deck, from: current) }
        }
        .frame(maxWidth: .infinity)
    }

    private func pageButton(_ glyph: String, label: String, enabled: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(glyph).skinFont(.title(20)).foregroundStyle(skin.color(enabled ? \.ink : \.dim))
                .frame(width: 44, height: 44).contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .disabled(!enabled)
        .accessibilityLabel(label)
    }
}

/// The card itself, drawn like a collectible game card (使用者 2026-12-06: the old one was too plain). From the top: the
/// series emblem, the character's name and the risk pips, the number; a big picture window with the code and the fund
/// on a dark plate at its foot; five block bars in the series' colour; the 特技 box; the collection line. Each series
/// has its own colour, like a card game's element. The rim and body follow the skin's own card (rounded, pixel block,
/// stitched paper, hand-drawn sheet). A fund the user holds is a foil card: a gold rim and a light that sweeps the picture.
struct DexCard: View {
    let fund: Fund
    let facts: DexFacts
    let among: [Fund]
    /// The picture window's height. The reveal makes it smaller when the whole card would not fit on the screen.
    var art: CGFloat = 200
    /// The user holds this fund.
    var held = false
    /// How far this fund's monster has grown on the viewer's real holding (企劃 1: growth follows the real
    /// position, so evolving is the portfolio growing, made visible). Nil where growth is not shown (the
    /// reveal), which draws the character at its plain size with no badge.
    var growth: MonsterGrowth.Progress? = nil
    @Environment(\.skin) private var skin

    var body: some View {
        let series = DexSeries.of(fund)
        let hue = Color(rgb: series.hue)
        let stats = Dex.stats(for: fund, among: among, facts: facts)
        let mates = among.filter { DexSeries.of($0) == series }.map(\.id).sorted()
        let number = mates.firstIndex(of: fund.id).map { $0 + 1 }
        let text = skin.onFill(skin.colors.card)
        let content = VStack(spacing: 8) {
            header(series, hue: hue, number: number, text: text)
            window(series, hue: hue)
            VStack(spacing: 6) {
                ForEach(DexText.bars(stats, fund: fund, facts: facts)) { bar in row(bar, hue: hue, text: text) }
            }
            .padding(.horizontal, 4)
            skill(hue: hue, text: text)
            HStack {
                Text("存股獸圖鑑")
                Spacer()
                Text("\(series.rawValue) \(number.map { String(format: "%03d", $0) } ?? "—") / \(mates.count)")
            }
            .skinFont(.mono(10))
            .foregroundStyle(text.opacity(0.55))
            .padding(.horizontal, 4)
            .accessibilityHidden(true)
        }
        .foregroundStyle(text)
        .padding(12)
        framed(content, hue: hue)
    }

    // MARK: Parts

    private func header(_ series: DexSeries, hue: Color, number: Int?, text: Color) -> some View {
        HStack(alignment: .center, spacing: 8) {
            // The series emblem, like a card game's element mark.
            ZStack {
                RegularHexagonShape().fill(hue)
                SkinImage(Self.art(series)).frame(width: 20, height: 20)
            }
            .frame(width: 34, height: 34)
            .accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 3) {
                // The name is in the system font: the names' rare characters are left out of the skin fonts.
                Text(DexCharacters.name(fund.id) ?? fund.name)
                    .font(.system(size: 19, weight: .heavy)).lineLimit(1).minimumScaleFactor(0.6)
                    .accessibilityIdentifier("dex-character-name")
                HStack(spacing: 5) {
                    Text(series.rawValue).skinFont(.mono(10))
                    risk(DexText.riskStars(fund), text: text)
                }
                .foregroundStyle(text.opacity(0.7))
            }
            Spacer(minLength: 4)
            // One line: stacked, the pixel font's tall number ran into 「No.」.
            HStack(alignment: .firstTextBaseline, spacing: 2) {
                Text("No.").skinFont(.mono(9))
                Text(number.map { String(format: "%03d", $0) } ?? "—").skinFont(.mono(15))
            }
            .foregroundStyle(skin.color(\.accent))
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(number.map { "\(series.rawValue)第 \($0) 號" } ?? series.rawValue)
        }
        .padding(.horizontal, 2)
    }

    /// The picture fills the window; the series' colour glows up from its foot, and the code and the fund sit on a
    /// dark plate there, light on dark in every skin (the renders are dark).
    private func window(_ series: DexSeries, hue: Color) -> some View {
        let shape = windowShape
        return ZStack(alignment: .bottom) {
            Color(rgb: 0x1E1D22)
            if let asset = DexCharacters.asset(fund.id) {
                Color.clear
                    .overlay {
                        Image(asset).resizable().interpolation(.high).scaledToFill().scaleEffect(artScale, anchor: .center)
                            .accessibilityLabel(DexCharacters.name(fund.id) ?? fund.id)
                            .accessibilityIdentifier("dex-character")
                    }
                    .clipped()
            } else {
                // A fund newer than the bundle: its series' object until it has a character of its own.
                SkinImage(Self.art(series)).frame(width: 96, height: 96).padding(.bottom, 30).accessibilityHidden(true)
            }
            RadialGradient(colors: [hue.opacity(glowOpacity), .clear], center: .bottom, startRadius: 0, endRadius: art * 0.8)
                .blendMode(.screen)
                .allowsHitTesting(false)
                .accessibilityHidden(true)
            if held { DexFoilSheen() }
            HStack(alignment: .firstTextBaseline, spacing: 8) {
                Text(fund.id).skinFont(.big(30)).lineLimit(1).minimumScaleFactor(0.5)
                    .accessibilityIdentifier("dex-code")
                Text(fund.name).skinFont(.body(12)).lineLimit(1).minimumScaleFactor(0.7)
                Spacer(minLength: 0)
            }
            .foregroundStyle(.white)
            .padding(.horizontal, 10).padding(.top, 24).padding(.bottom, 7)
            .background(LinearGradient(colors: [.black.opacity(0), .black.opacity(0.8)], startPoint: .top, endPoint: .bottom))
        }
        .frame(maxWidth: .infinity)
        .frame(height: art)
        .clipShape(shape)
        .overlay(shape.stroke(hue, lineWidth: 2))
        .overlay(alignment: .topTrailing) {
            if held {
                Text("持有中").font(.system(size: 10, weight: .bold))
                    .foregroundStyle(Color(rgb: 0xFFE08A))
                    .padding(.horizontal, 7).padding(.vertical, 3)
                    .background(Capsule().fill(.black.opacity(0.65)))
                    .overlay(Capsule().strokeBorder(Color(rgb: 0xFFE08A).opacity(0.6), lineWidth: 1))
                    .padding(8)
            }
        }
        .overlay(alignment: .topLeading) {
            if let growth, growth.stage != .unheld {
                Text(growth.stage.label).font(.system(size: 10, weight: .bold))
                    .foregroundStyle(.white)
                    .padding(.horizontal, 7).padding(.vertical, 3)
                    .background(Capsule().fill(.black.opacity(0.65)))
                    .overlay(Capsule().strokeBorder(hue.opacity(0.8), lineWidth: 1))
                    .padding(8)
                    .accessibilityLabel("成長階段 \(growth.stage.label)")
                    .accessibilityIdentifier("dex-growth-badge")
            }
        }
    }

    /// The character grows with its stage (企劃 1): a seedling is drawn a little small, a fully grown one
    /// fills more of the window. The base 1.12 is the fill the window was tuned with; no growth (the reveal)
    /// keeps it.
    private var artScale: CGFloat {
        guard let growth else { return 1.12 }
        let factor: [MonsterStage: CGFloat] = [.unheld: 0.92, .seedling: 0.96, .growing: 1.02, .mature: 1.09, .ultimate: 1.17]
        return 1.12 * (factor[growth.stage] ?? 1)
    }

    /// The series glow under the character, stronger the further the monster has grown.
    private var glowOpacity: Double {
        guard let growth else { return 0.55 }
        return 0.4 + 0.1 * Double(growth.stage.rawValue)
    }

    private var windowShape: AnyShape {
        skin.style.button == .pixelBlock ? AnyShape(Rectangle()) : AnyShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
    }

    /// Five pips, neutral, never the accent: a risk level, and gold would read as "better".
    private func risk(_ count: Int, text: Color) -> some View {
        HStack(spacing: 2) {
            Text("風險").skinFont(.mono(10)).padding(.trailing, 1)
            ForEach(1...5, id: \.self) { i in
                RoundedRectangle(cornerRadius: 1.5).fill(i <= count ? text : text.opacity(0.2)).frame(width: 7, height: 7)
            }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("風險等級 \(fund.riskLevel)，依資產類型粗估，\(count) 格，共 5 格")
    }

    private func row(_ bar: DexBar, hue: Color, text: Color) -> some View {
        HStack(spacing: 6) {
            Text(bar.title).skinFont(.body(11)).lineLimit(1).frame(minWidth: 52, alignment: .leading)
            HStack(spacing: 2) {
                ForEach(0..<10, id: \.self) { i in
                    RoundedRectangle(cornerRadius: 2)
                        .fill(i < bar.blocks ? hue : text.opacity(0.1))
                        .frame(maxWidth: .infinity).frame(height: 8)
                }
            }
            Text(bar.value).skinFont(.mono(11)).lineLimit(1).frame(minWidth: 56, alignment: .trailing)
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(bar.blocks > 0 ? "\(bar.title) \(bar.blocks) 格，共 10 格" : "\(bar.title) 沒有資料")
        .accessibilityValue(bar.value)
        .accessibilityIdentifier("dex-bar-\(bar.id)")
    }

    private func skill(hue: Color, text: Color) -> some View {
        VStack(alignment: .leading, spacing: 3) {
            Text("特技").skinFont(.title(11)).foregroundStyle(hue)
            Text(DexText.skill(fund, fee: AnnualFeeCatalog.bundled?.records[fund.id])).skinFont(.body(12))
                .fixedSize(horizontal: false, vertical: true)
        }
        .padding(.vertical, 9).padding(.leading, 14).padding(.trailing, 10)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(text.opacity(0.07))
        .overlay(alignment: .leading) { hue.frame(width: 4) }
        .clipShape(RoundedRectangle(cornerRadius: skin.style.button == .pixelBlock ? 0 : 10))
        .accessibilityElement(children: .combine)
    }

    /// The skin's own card around it all, with a rim in the series' colour, or gold on a foil card.
    @ViewBuilder private func framed<V: View>(_ content: V, hue: Color) -> some View {
        let card = skin.color(\.card)
        let rim: AnyShapeStyle = held
            ? AnyShapeStyle(LinearGradient(colors: [Color(rgb: 0xF6D27A), Color(rgb: 0xB8862E), Color(rgb: 0xFBE7A8), Color(rgb: 0x9C6B1E)],
                                           startPoint: .topLeading, endPoint: .bottomTrailing))
            : AnyShapeStyle(hue)
        switch skin.style.button {
        case .hex:
            content
                .background(RoundedRectangle(cornerRadius: 20).fill(card))
                .overlay(RoundedRectangle(cornerRadius: 20).strokeBorder(rim, lineWidth: 4))
        case .pixelBlock:
            content
                .background(Rectangle().fill(card).hardShadow(skin.extra(2, or: \.line)))
                .overlay(Rectangle().strokeBorder(rim, lineWidth: 4))
        case .paperStitch:
            content.padding(3)
                .background(RoundedRectangle(cornerRadius: 16).fill(card).paperShadow())
                .overlay(RoundedRectangle(cornerRadius: 16).strokeBorder(rim, lineWidth: 3))
                .overlay(StitchSeam(color: skin.color(\.dim), cornerRadius: 12, inset: 6, lineWidth: 1.2))
        case .sketchBox:
            let seed = SkinSeed.of(fund.id)
            content.padding(2)
                .background(SketchBoxShape(seed: seed, wobble: 2, overshoot: false).fill(card))
                .overlay(SketchBoxShape(seed: seed, wobble: 2)
                    .stroke(held ? rim : AnyShapeStyle(skin.color(\.ink)), style: StrokeStyle(lineWidth: 3, lineCap: .round, lineJoin: .round)))
        }
    }

    /// The series' object, drawn in the current skin: its emblem, and the art of a fund that has no character.
    static func art(_ series: DexSeries) -> SkinArtName {
        switch series {
        case .marketCap: return .pocketIcon
        case .highDividend: return .dividends
        case .bond: return .goal
        case .theme: return .badge
        }
    }
}

extension DexSeries {
    /// The series' own colour on its cards, like an element in a card game. The same in every skin, so a series is
    /// known at a glance.
    var hue: UInt32 {
        switch self {
        case .marketCap: return 0x4C8DF0
        case .highDividend: return 0xF06A3C
        case .bond: return 0x22B3A0
        case .theme: return 0x9A6BEE
        }
    }
}

/// The foil card's light: a soft rainbow band that sweeps across the picture, then rests, every four seconds. It holds still
/// under Reduce Motion and UI tests.
struct DexFoilSheen: View {
    @Environment(\.motionReduced) private var reduceMotion

    var body: some View {
        let still = reduceMotion || AmbientMotion.uiTesting
        TimelineView(.animation(minimumInterval: nil, paused: still)) { context in
            GeometryReader { g in
                let phase = still ? 0.45 : Self.phase(context.date.timeIntervalSinceReferenceDate)
                LinearGradient(stops: [
                    .init(color: .clear, location: 0),
                    .init(color: Color(rgb: 0xFF9AD8).opacity(0.35), location: 0.4),
                    .init(color: Color(rgb: 0x9AE8FF).opacity(0.45), location: 0.5),
                    .init(color: Color(rgb: 0xFFF6A0).opacity(0.4), location: 0.6),
                    .init(color: .clear, location: 1),
                ], startPoint: .leading, endPoint: .trailing)
                .frame(width: g.size.width * 0.55, height: g.size.height * 1.8)
                .rotationEffect(.degrees(20))
                .position(x: (-0.3 + 1.6 * phase) * g.size.width, y: g.size.height / 2)
            }
        }
        .blendMode(.screen)
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }

    /// Where the band is (0 = off the left edge, 1 = off the right): it crosses in the first 45% of each 4 s, then rests.
    nonisolated static func phase(_ time: TimeInterval) -> Double {
        let cycle = time.truncatingRemainder(dividingBy: 4) / 4
        return min(1, cycle / 0.45)
    }
}
