import SwiftUI

/// ETF 圖鑑卡 (spec 5.6), as redesigned (使用者 2026-12-07, design/redesign/3-dex-card.png): at the top the series, how
/// many of it are collected and a thin bar of that, opening the 收藏冊; the collectible card (`DexCard`) with small round
/// ‹ › buttons over its edges at the picture's middle; three tabs under it, one panel at a time (特質, 特技,
/// 對戰數值); 「加入怪獸」 as the one big button, 「PK 比一比 ›」 a link under it. 「拿去對戰」 and 「訓練」 for a collected
/// card moved into the 對戰數值 panel. Swiping left or right (or ‹ ›) moves through the collected cards and stops at
/// the first and the last; with Reduce Motion cards fade.
struct DexCardView: View {
    let symbol: String
    @EnvironmentObject private var store: PortfolioStore
    @Environment(\.skin) private var skin
    @Environment(\.motionReduced) private var reduceMotion
    @Environment(\.lobbyNavigation) private var navigation
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    /// The card on screen once the user has swiped; nil shows `symbol`.
    @State private var swiped: String?
    @State private var forward = true
    /// The catalogue's facts and unique funds, built once when the screen appears (they rank the whole catalogue, so
    /// they are not rebuilt on every swipe).
    @State private var ranking: (facts: DexFacts, funds: [Fund])?
    /// The tab under the card; it stays as the user swipes.
    @State private var panel: DexCardPanel = .story
    /// A card on screen that has been lit or turned foil since its last reveal plays it here (`pendingDexReveal`).
    @State private var reveal: DexRevealItem?

    var body: some View {
        let current = swiped ?? symbol
        let deck = store.dexDeck(opened: symbol, showing: current)
        let fund = store.dexFund(current)
        let series = DexSeries.of(fund)
        let game = store.data.game ?? GameState()
        let progress = game.seriesProgress(series, funds: ranking?.funds ?? [])
        Page {
            seriesHeader(series, got: progress.got, total: progress.total)
            cardStack(fund, current: current, deck: deck)
            // 企劃 1: a held fund's monster grows with the real holding; the section says how far to the next stage.
            if store.data.holdings.contains(where: { $0.symbol == current }) {
                growthSection(store.monsterGrowth(for: current))
            }
            DexPanelPicker(selection: $panel)
            panelView(fund, current: current, series: series, game: game)
            actions(current)
            Text(Self.footnote(DexSnapshot.bundled))
                .skinFont(.body(11)).skinForeground(\.sub)
                .accessibilityIdentifier("dex-footnote")
        }
        .task { if ranking == nil { ranking = (store.dexFacts(), store.dexFunds) } }
        .onAppear { showReveal(current) }
        .onChange(of: current) { _, code in showReveal(code) }
        .fullScreenCover(item: $reveal) { item in
            DexRevealView(item: item, onAccept: { reveal = nil })
                .environmentObject(store)
                .environment(\.skin, skin)
                .preferredColorScheme(SkinStore.shared.colorScheme)
        }
        .navigationTitle("ETF 圖鑑").navigationBarTitleDisplayMode(.inline)
        .toolbarBackground(.hidden, for: .navigationBar)
    }

    /// Plays `code`'s reveal when the card has been lit or turned foil since it was last shown. Only the ETF page
    /// collects a card: the card screen never does. The demo screenshots skip it.
    private func showReveal(_ code: String) {
        guard reveal == nil, !DemoArguments.quietToasts, let grown = store.pendingDexReveal(code) else { return }
        store.markDexShown(code, grown)
        reveal = DexRevealItem(symbol: code, visit: FundVisit(), stage: grown, upgrade: true)
    }

    /// How the bars are made and where the numbers come from (spec G5: facts only).
    static func footnote(_ snapshot: DexSnapshot?) -> String {
        let data = snapshot.map { "規模、受益人數、殖利率（近一年配息 ÷ 收盤價）與波動（近一年每日漲跌的年化標準差）取自證交所與櫃買中心公開資料，截至 \($0.asOf)。" } ?? ""
        return "能力條把官方數據換算成 1–10 格：費用越低、上市越久、規模越大、殖利率越高、波動越大，格數越多；規模與上市時間在全部 ETF 裡排，殖利率與波動在同類型裡排。"
            + data + "缺資料顯示「—」。只描述事實，不是評分或推薦。"
    }

    // MARK: Parts

    /// 「市值型系列　已收集 3 / 50」 and a thin bar of it; the whole line opens the 收藏冊 (where the old 「›」 went).
    /// One line where it fits; on a narrow phone or at a larger text size the bar drops under the words, and at the
    /// accessibility sizes each part takes its own line and the words wrap, so nothing runs off the screen.
    private func seriesHeader(_ series: DexSeries, got: Int, total: Int) -> some View {
        let name = Text("\(series.rawValue)系列").skinFont(.title(15)).foregroundStyle(skin.color(\.ink))
        let count = Text("已收集 \(got) / \(total)").skinFont(.mono(12)).foregroundStyle(skin.color(\.sub))
        // The pixel bar needs room for its frame and one row of blocks.
        let bar = SkinBar(value: DexPager.collected(got: got, total: total), height: skin.style.button == .pixelBlock ? 10 : 5,
                          label: "收集進度")
        let stacked = VStack(alignment: .leading, spacing: 6) {
            name.fixedSize(horizontal: false, vertical: true)
            count.fixedSize(horizontal: false, vertical: true)
            bar
        }
        return NavigationLink(value: AppRoute.dexBook) {
            Group {
                if dynamicTypeSize.isAccessibilitySize {
                    stacked
                } else {
                    ViewThatFits(in: .horizontal) {
                        HStack(spacing: 10) {
                            name.lineLimit(1).fixedSize()
                            count.lineLimit(1).fixedSize()
                            Spacer(minLength: 12)
                            bar.frame(width: 110)
                        }
                        VStack(alignment: .leading, spacing: 6) {
                            HStack(spacing: 10) {
                                name.lineLimit(1).fixedSize()
                                count.lineLimit(1).fixedSize()
                            }
                            bar
                        }
                        stacked
                    }
                }
            }
            .frame(maxWidth: .infinity, minHeight: 44, alignment: .leading)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel("\(series.rawValue)系列，已收集 \(got) / \(total)")
        .accessibilityHint("打開圖鑑收藏冊")
        .accessibilityIdentifier("dex-open-book")
    }

    /// The card, swiped or stepped with the round buttons over its edges at the middle of its picture (`DexArtBoundsKey`).
    private func cardStack(_ fund: Fund, current: String, deck: [String]) -> some View {
        let index = deck.firstIndex(of: current) ?? 0
        return ZStack {
            if let ranking {
                DexCard(fund: fund, facts: ranking.facts, among: ranking.funds,
                        held: store.data.holdings.contains { $0.symbol == fund.id }, stage: store.dexLook(fund.id),
                        cosmeticFrame: CardFrameLook(store.data.game ?? GameState()),
                        growth: store.data.holdings.contains { $0.symbol == fund.id } ? store.monsterGrowth(for: fund.id) : nil)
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
        .overlayPreferenceValue(DexArtBoundsKey.self) { anchor in
            GeometryReader { proxy in
                if let anchor {
                    arrows(midY: proxy[anchor].midY, width: proxy.size.width, index: index, deck: deck, current: current)
                }
            }
        }
    }

    /// ‹ over the left edge and › over the right, each hidden where the deck stops (it does not wrap).
    private func arrows(midY: CGFloat, width: CGFloat, index: Int, deck: [String], current: String) -> some View {
        let shown = DexPager.arrows(index: index, count: deck.count)
        let page = DexPager.pageText(index: index, count: deck.count)
        return ZStack {
            if shown.previous {
                arrow("chevron.left", label: "上一張", id: "dex-previous", page: page) { move(-1, in: deck, from: current) }
                    .position(x: 0, y: midY)
            }
            if shown.next {
                arrow("chevron.right", label: "下一張", id: "dex-next", page: page) { move(1, in: deck, from: current) }
                    .position(x: width, y: midY)
            }
        }
    }

    private func arrow(_ symbol: String, label: String, id: String, page: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            DexArrowFace(symbol: symbol, seed: SkinSeed.of(id))
                .frame(width: 44, height: 44)
                .contentShape(Rectangle())
        }
        .buttonStyle(PressableStyle())
        .accessibilityLabel(label)
        .accessibilityValue(page)
        .accessibilityIdentifier(id)
    }

    /// The chosen tab's panel.
    @ViewBuilder private func panelView(_ fund: Fund, current: String, series: DexSeries, game: GameState) -> some View {
        switch panel {
        case .story:
            if let story = DexCharacters.story(current) {
                DexStoryView(name: DexCharacters.name(current) ?? fund.name, story: story, heading: false).id(current)
            } else {
                SkinCard {
                    Text(DexCardPanel.noStory).skinFont(.body(14)).fixedSize(horizontal: false, vertical: true)
                        .accessibilityIdentifier("dex-story")
                }
            }
        case .skill:
            DexSkillPanel(fund: fund, holders: ranking?.facts.holders[fund.id]).id(current)
        case .battle:
            DexBattlePanel(code: current, series: series, info: battleInfo(current, game: game, series: series)).id(current)
        }
    }

    private func battleInfo(_ code: String, game: GameState, series: DexSeries) -> DexBattleInfo? {
        DexBattleInfo.make(code: code, game: game, listed: store.dexFunds.contains { $0.id == code }, series: series)
    }

    /// 「加入怪獸」, the one big button (black-gold fills its hexagon with the accent, the mock's yellow), and 「PK 比一比 ›」
    /// as a link under it.
    private func actions(_ current: String) -> some View {
        VStack(spacing: 2) {
            NavigationLink(value: AppRoute.holdingForm(id: nil, symbol: current)) {
                HStack(spacing: 6) {
                    // The pixel skin's primary button already leads with its own 「▶」.
                    if skin.style.button != .pixelBlock { Text("＋").accessibilityHidden(true) }
                    Text("加入怪獸")
                }
            }
            .buttonStyle(SkinButtonStyle(primary: true, seed: SkinSeed.of("加入怪獸"), stretch: true, accent: true))
            .accessibilityLabel("加入怪獸")
            .accessibilityIdentifier("dex-add-pocket")
            Button { compare(current) } label: {
                HStack(spacing: 4) {
                    Text("PK 比一比")
                    Text("›").accessibilityHidden(true)
                }
                .skinFont(.title(14))
                .foregroundStyle(linkColor)
                .frame(minWidth: 44, minHeight: 44)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel("PK 比一比")
            .accessibilityIdentifier("dex-compare")
        }
        .frame(maxWidth: .infinity)
    }

    /// A text link in the accent; the sketch skin's highlighter yellow does not read as text on white, so its pen ink.
    private var linkColor: Color {
        skin.style.button == .sketchBox ? skin.color(\.ink) : skin.color(\.accent)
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
        return paths.joined(separator: "，或") + "，就進化到「\(next.label)」階段。"
    }

    // MARK: Actions

    private func compare(_ current: String) {
        do { try store.appendToComparison(current); navigation.push(.comparison) } catch { store.message = error.localizedDescription }
    }

    private func move(_ step: Int, in deck: [String], from current: String) {
        guard let i = deck.firstIndex(of: current), deck.indices.contains(i + step) else { return }
        forward = step > 0
        withAnimation(reduceMotion ? .easeInOut(duration: 0.25) : .snappy(duration: 0.3)) { swiped = deck[i + step] }
    }
}

/// The deck's ‹ › and the header's bar, as plain numbers for the tests.
enum DexPager {
    /// Which of ‹ and › show: the deck stops at its first and last card, so there is no ‹ on the first and no › on the last.
    static func arrows(index: Int, count: Int) -> (previous: Bool, next: Bool) {
        (index > 0, index < count - 1)
    }

    /// What VoiceOver says with ‹ and › (the 「1 / 359」 line under the card is gone).
    static func pageText(index: Int, count: Int) -> String { "第 \(index + 1) 張，共 \(count) 張" }

    /// The series' collected share for the header's bar, 0 while the series has nothing to collect.
    static func collected(got: Int, total: Int) -> Double {
        guard total > 0 else { return 0 }
        return min(1, max(0, Double(got) / Double(total)))
    }
}

/// Where the card's picture window is, so the ‹ › buttons sit at its middle whatever the header's text size.
struct DexArtBoundsKey: PreferenceKey {
    static var defaultValue: Anchor<CGRect>? { nil }
    static func reduce(value: inout Anchor<CGRect>?, nextValue: () -> Anchor<CGRect>?) {
        // While one card slides out and the next in, the first one reported wins.
        if value == nil { value = nextValue() }
    }
}

/// A small round button face with a chevron, in the skin's shapes: a dark disc on the dark skins, the page's paper on the
/// light ones, a square block in pixel, a pen circle in sketch.
struct DexArrowFace: View {
    let symbol: String
    let seed: UInt64
    @Environment(\.skin) private var skin

    var body: some View {
        let chevron = Image(systemName: symbol).font(.system(size: 13, weight: .bold)).foregroundStyle(skin.color(\.ink))
        switch skin.style.button {
        case .hex, .paperStitch:
            chevron.frame(width: 32, height: 32)
                .background(Circle().fill(skin.color(\.page).opacity(0.92)))
                .overlay(Circle().strokeBorder(skin.color(\.dim), lineWidth: 1))
        case .pixelBlock:
            chevron.frame(width: 30, height: 30)
                .background(Rectangle().fill(skin.color(\.page)).hardShadow(skin.extra(2, or: \.line), offset: 2))
                .overlay(Rectangle().strokeBorder(skin.color(\.ink), lineWidth: 2))
        case .sketchBox:
            chevron.frame(width: 32, height: 32)
                .background(SketchCircleShape(seed: seed).fill(skin.color(\.card)))
                .overlay(SketchCircleShape(seed: seed).stroke(skin.color(\.ink), style: StrokeStyle(lineWidth: 1.8, lineCap: .round)))
        }
    }
}

/// The three tabs under the card (使用者 2026-12-07). The first was 「為什麼長這樣」 until 使用者 2026-12-08 asked for
/// a better name, 「特質」 for one: what about the fund the character is drawn from.
enum DexCardPanel: String, CaseIterable, Hashable {
    case story, skill, battle

    var title: String {
        switch self {
        case .story: return "特質"
        case .skill: return "特技"
        case .battle: return "對戰數值"
        }
    }

    /// A fund listed after this bundle was built has no character, so no story yet.
    static let noStory = "這檔 ETF 比這版圖鑑新，還沒有自己的角色，卡上先畫它系列的圖案。"
}

/// The tabs: in black-gold a pill in the accent on a dark rounded track, as the mock draws them; the other skins' own
/// filled segments (`SkinSegmented`), which mark the chosen one in their accent too. Each tab is at least 44pt tall.
/// 使用者 2026-12-07: the three tabs share the track equally and each name is centred in its tab
/// (`SegmentLayout`); a name that does not fit shrinks, and at the accessibility text sizes, if
/// shrinking is not enough, wraps onto centred lines.
struct DexPanelPicker: View {
    @Binding var selection: DexCardPanel
    @Environment(\.skin) private var skin
    @Environment(\.motionReduced) private var reduceMotion
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @Namespace private var pill

    var body: some View {
        if skin.style.button == .hex {
            EqualWidthRow(spacing: 4) {
                ForEach(DexCardPanel.allCases, id: \.self) { panel in tab(panel) }
            }
            .padding(.horizontal, 4)
            .background(RoundedRectangle(cornerRadius: 22, style: .continuous).fill(skin.color(\.card)))
        } else {
            SkinSegmented(DexCardPanel.allCases, selection: $selection, look: .filled, title: { $0.title },
                          identifier: { "dex-tab-\($0.rawValue)" })
        }
    }

    private func tab(_ panel: DexCardPanel) -> some View {
        let on = panel == selection
        return Button { choose(panel) } label: {
            Text(panel.title).skinFont(.title(13)).segmentLabel(dynamicTypeSize)
                .foregroundStyle(on ? skin.onFill(skin.colors.accent) : skin.color(\.sub))
                .padding(.horizontal, 6)
                // As tall as the row, so a wrapped name's pill and the others' are the same height.
                .frame(maxWidth: .infinity, minHeight: 36, maxHeight: .infinity)
                .background {
                    // A capsule at the usual 36pt; a rounded block, not a lozenge, when a wrapped name makes it taller.
                    if on {
                        RoundedRectangle(cornerRadius: 18, style: .continuous).fill(skin.color(\.accent))
                            .matchedGeometryEffect(id: "pill", in: pill)
                    }
                }
                // The pill is 36pt; its tap area reaches the track's full 44pt.
                .padding(.vertical, 4)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(panel.title)
        .accessibilityAddTraits(on ? .isSelected : [])
        .accessibilityIdentifier("dex-tab-\(panel.rawValue)")
    }

    private func choose(_ panel: DexCardPanel) {
        guard panel != selection else { return }
        withAnimation(reduceMotion ? nil : SkinMotion.of(skin).spring) { selection = panel }
    }
}

/// Under the card (使用者 2026-12-07): why the character looks the way it does, from its fund's facts, and three tags of
/// those facts. Facts only, like the card's bars. Under the tab 「特質」 the tab names it, so no heading there.
struct DexStoryView: View {
    let name: String
    let story: CharacterStory
    var heading = true
    @Environment(\.skin) private var skin

    var body: some View {
        SkinCard {
            VStack(alignment: .leading, spacing: 8) {
                if heading {
                    HStack(spacing: 8) {
                        SkinHeadingMark()
                        // The name is in the system font, as on the card: its rare characters are not in the skin fonts.
                        Text("\(name)的特質").font(.system(size: 15, weight: .bold)).lineLimit(1).minimumScaleFactor(0.7)
                    }
                    .accessibilityAddTraits(.isHeader)
                }
                Text(story.why).font(.system(size: 14)).lineSpacing(3)
                    .fixedSize(horizontal: false, vertical: true)
                    .accessibilityIdentifier("dex-story")
                // Three tags in one row; a long one shrinks a little rather than wrapping.
                HStack(spacing: 6) {
                    ForEach(story.traits, id: \.self) { trait in
                        Text(trait).font(.system(size: 12, weight: .semibold)).lineLimit(1).minimumScaleFactor(0.75)
                            .padding(.horizontal, 9).padding(.vertical, 4)
                            .background(Capsule().fill(skin.color(\.accent).opacity(0.16)))
                            .overlay(Capsule().strokeBorder(skin.color(\.accent).opacity(0.5), lineWidth: 1))
                    }
                }
                .accessibilityElement(children: .combine)
                .accessibilityLabel("特質：" + story.traits.joined(separator: "、"))
            }
        }
    }
}

/// 「特技」: the card's 特技 line, then what the fund is in plain facts (`DexText.skillFacts`): how it is run, what and where
/// it holds, its published fee in parts, its holders, listing day, fund house and rough risk. Facts only, never advice.
struct DexSkillPanel: View {
    let fund: Fund
    /// 受益人數 from the bundled snapshot, when it has it; its row names the snapshot's day.
    let holders: Int?
    @Environment(\.skin) private var skin
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        let fee = AnnualFeeCatalog.bundled?.records[fund.id]
        SkinCard {
            VStack(alignment: .leading, spacing: 10) {
                Text(DexText.skill(fund, fee: fee)).skinFont(.body(14)).lineSpacing(3)
                    .fixedSize(horizontal: false, vertical: true)
                    .accessibilityIdentifier("dex-skill")
                SkinDivider(seed: 5)
                ForEach(DexText.skillFacts(fund, fee: fee, holders: holders, asOf: DexSnapshot.bundled?.asOf)) { row in
                    let title = Text(row.title).skinFont(.body(12)).foregroundStyle(skin.color(\.sub))
                    let value = Text(row.value).skinFont(.body(13))
                        .fixedSize(horizontal: false, vertical: true)
                        .frame(maxWidth: .infinity, alignment: .leading)
                    Group {
                        // At the accessibility sizes a four-character title no longer fits its 64 pt column, so it
                        // goes above its value instead of stacking one character per line.
                        if dynamicTypeSize.isAccessibilitySize {
                            VStack(alignment: .leading, spacing: 2) {
                                title.fixedSize(horizontal: false, vertical: true)
                                value
                            }
                        } else {
                            HStack(alignment: .firstTextBaseline, spacing: 12) {
                                title.frame(width: 64, alignment: .leading)
                                value
                            }
                        }
                    }
                    .accessibilityElement(children: .combine)
                    .accessibilityIdentifier("dex-skill-\(row.id)")
                }
            }
        }
    }
}

/// 「對戰數值」: the card as it goes into a battle deck (`GameState.deckCard`): its level, 攻守體速, series matchup and
/// moves, then 「拿去對戰」 and 「訓練」 for a collected card (moved here from under the card). Game rules only, never
/// fund data; `info` nil says plainly that the card has none.
struct DexBattlePanel: View {
    let code: String
    let series: DexSeries
    let info: DexBattleInfo?
    @Environment(\.skin) private var skin

    var body: some View {
        SkinCard {
            VStack(alignment: .leading, spacing: 10) {
                if let info {
                    numbers(info)
                    DexBattleButtons(code: code)
                } else {
                    Text(DexBattleInfo.unavailable).skinFont(.body(14)).fixedSize(horizontal: false, vertical: true)
                        .accessibilityIdentifier("dex-battle-none")
                }
                BattleDisclaimer()
            }
        }
    }

    @ViewBuilder private func numbers(_ info: DexBattleInfo) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: 6) {
            Text("Lv\(info.card.level)").skinFont(.big(26)).accessibilityIdentifier("dex-battle-level")
            Text("/ \(Training.maxLevel)").skinFont(.mono(12)).foregroundStyle(skin.color(\.sub)).accessibilityHidden(true)
            Spacer(minLength: 8)
            SkinTag(series.rawValue)
        }
        if !info.collected {
            Text(DexBattleInfo.notCollected).skinFont(.body(12)).foregroundStyle(skin.color(\.sub))
                .fixedSize(horizontal: false, vertical: true)
        }
        ForEach(BattleStat.allCases, id: \.self) { stat in statRow(stat, value: info.card.alloc.value(stat)) }
        SkinDivider(seed: 9)
        VStack(alignment: .leading, spacing: 3) {
            Text("相剋").skinFont(.title(13))
            Text(DexBattleInfo.typeLine(series)).skinFont(.body(12)).foregroundStyle(skin.color(\.sub))
                .fixedSize(horizontal: false, vertical: true)
        }
        .accessibilityElement(children: .combine)
        ForEach(info.moves, id: \.self) { move in
            VStack(alignment: .leading, spacing: 3) {
                Text("招式・\(move.name)").skinFont(.title(13))
                Text(info.enhanced ? move.enhancedSummary : move.summary).skinFont(.body(12)).foregroundStyle(skin.color(\.sub))
                    .fixedSize(horizontal: false, vertical: true)
            }
            .accessibilityElement(children: .combine)
        }
        if info.card.lv10 == .boost {
            Text("Lv10：相剋加成 ×1.7").skinFont(.body(12))
        }
    }

    private func statRow(_ stat: BattleStat, value: Int) -> some View {
        HStack(spacing: 8) {
            // One glyph can not wrap: at the accessibility sizes the column grows with it rather than cutting it.
            Text(stat.label).skinFont(.title(13)).fixedSize().frame(minWidth: 22, alignment: .leading)
            SkinBar(value: DexBattleInfo.fraction(stat, value: value), tint: Color(rgb: series.hue), height: 10, label: stat.label)
            Text("\(value)").skinFont(.mono(13)).frame(minWidth: 30, alignment: .trailing)
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("\(stat.label) \(value)")
        .accessibilityIdentifier("dex-battle-\(stat.rawValue)")
    }
}

/// What the 對戰數值 tab shows of a card: the card as the battle rules take it into a deck, and whether it is collected.
struct DexBattleInfo: Equatable {
    let card: DeckCard
    let collected: Bool

    /// The moves it brings: its own, plus the second at level 10 when it learnt it.
    var moves: [BattleMove] { BattleMoves.moves(for: card) }
    /// From `Training.enhanceLevel` its moves are stronger.
    var enhanced: Bool { card.level >= Training.enhanceLevel }

    /// nil when the card can not fight: only funds the catalogue lists, with a valid code, go into a deck
    /// (`BattleDeck.candidates`). A card not collected shows its level-1 numbers.
    static func make(code: String, game: GameState, listed: Bool, series: DexSeries) -> DexBattleInfo? {
        guard listed, DataChecks.code(code) else { return nil }
        return DexBattleInfo(card: game.deckCard(code: code, order: 1, series: series), collected: game.collected[code] != nil)
    }

    /// The series that beats `series` on the type wheel.
    static func beatenBy(_ series: DexSeries) -> DexSeries {
        DexSeries.allCases.first { $0.counters == series } ?? series
    }

    /// 「市值型剋主題、被債券剋。」 and what that does: a game rule only.
    static func typeLine(_ series: DexSeries) -> String {
        "\(series.rawValue)剋\(series.counters.rawValue)、被\(beatenBy(series).rawValue)剋。剋到對方傷害 ×1.5，被剋 ×0.75。"
    }

    /// A stat's value as a share of the most it can reach (every point of a level-10 card in it).
    static func fraction(_ stat: BattleStat, value: Int) -> Double {
        let most = stat.base + stat.perPoint * (Training.maxLevel - 1)
        guard most > 0 else { return 0 }
        return min(1, max(0, Double(value) / Double(most)))
    }

    static let notCollected = "還沒收集這張卡：收集後才能訓練、放進牌組。下面是 Lv1 的起始數值。"
    static let unavailable = "這張卡沒有對戰數值：只有目前 ETF 清單上的卡能放進牌組。"
}


/// The card itself, drawn like a collectible game card (使用者 2026-12-06: the old one was too plain). From the top: the
/// series emblem, the character's name and the risk pips, the number; a big picture window with the code and the fund
/// on a dark plate at its foot; five block bars in the series' colour; the 特技 box; the collection line. Each series
/// has its own colour, like a card game's element. The rim and body follow the skin's own card (rounded, pixel block,
/// stitched paper, hand-drawn sheet). A fund held for `DexStage.foilDays` is a foil card: a glowing gold rim with a
/// glint that runs round it; the picture itself is never lit (the owner, 2026-12-09: the rim shines, not the character).
/// A frame bought in 金幣商店 (`cosmeticFrame`) is a band outside that rim (`CardFrameMat`): the rim, gold or the
/// series' colour, and the foil glint stay as they are, so a frame never hides that a fund is held.
struct DexCard: View {
    let fund: Fund
    let facts: DexFacts
    let among: [Fund]
    /// The picture window's height. The reveal makes it smaller when the whole card would not fit on the screen.
    var art: CGFloat = 200
    /// The user holds this fund: the 「持有中」 tag.
    var held = false
    /// How far the card has grown (`DexCardStage`): a shadow hides the picture and the character's name, a foil card
    /// gets the shining gold rim. The fund's own facts show at every stage.
    var stage: DexCardStage = .lit
    /// The card frame worn from 金幣商店; nil for the plain card.
    var cosmeticFrame: CardFrameLook? = nil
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
        // The bought frame goes outside the rim; the sketch band follows the card's own wobble (the same seed).
        framed(content, hue: hue).cardFrame(cosmeticFrame, seed: SkinSeed.of(fund.id))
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
                Text(stage == .shadow ? "？？？" : (DexCharacters.name(fund.id) ?? fund.name))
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

    /// The character's head and upper body fill the window above its foot (CharacterArt, 使用者 2026-12-07: at least the
    /// upper body, big); the series' colour glows up from the foot, and the code and the fund sit on a dark plate
    /// there, light on dark in every skin (the renders are dark).
    private func window(_ series: DexSeries, hue: Color) -> some View {
        let shape = windowShape
        return ZStack(alignment: .bottom) {
            Color(rgb: 0x1E1D22)
            if DexCharacters.asset(fund.id) != nil {
                CharacterArt(code: fund.id, foot: art * CGFloat(CharacterFraming.cardFoot), fit: .upperBody,
                             label: stage == .shadow ? "還沒點亮的角色" : (DexCharacters.name(fund.id) ?? fund.id),
                             identifier: "dex-character")
                    // A shadow card: the character as a dark outline until the fund is held.
                    .grayscale(stage == .shadow ? 1 : 0)
                    .brightness(stage == .shadow ? -0.5 : 0)
                    // 企劃 1: the character grows with its stage (the window clips it).
                    .scaleEffect(growthScale, anchor: .bottom)
                if stage == .shadow {
                    Text("？").font(.system(size: art * 0.4, weight: .black)).foregroundStyle(.white.opacity(0.22))
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                        .accessibilityHidden(true)
                }
            } else {
                // A fund newer than the bundle: its series' object until it has a character of its own.
                SkinImage(Self.art(series)).frame(width: 96, height: 96).padding(.bottom, 30).accessibilityHidden(true)
            }
            RadialGradient(colors: [hue.opacity(glowOpacity), .clear], center: .bottom, startRadius: 0, endRadius: art * 0.8)
                .blendMode(.screen)
                .allowsHitTesting(false)
                .accessibilityHidden(true)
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
        // Where the picture is, for the dex card's ‹ › buttons (`DexArtBoundsKey`); nothing else reads it.
        .anchorPreference(key: DexArtBoundsKey.self, value: .bounds) { $0 }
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

    /// The character grows with its stage (企劃 1): a seedling is drawn a little small, a fully grown one fills more
    /// of the window. No growth (the reveal, a card not held) keeps CharacterArt's own framing.
    private var growthScale: CGFloat {
        guard let growth else { return 1 }
        let factor: [MonsterStage: CGFloat] = [.unheld: 1, .seedling: 0.96, .growing: 1.02, .mature: 1.09, .ultimate: 1.17]
        return factor[growth.stage] ?? 1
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

    /// The skin's own card around it all, with a rim in the series' colour, or gold on a foil card (`DexCardStage.foil`).
    @ViewBuilder private func framed<V: View>(_ content: V, hue: Color) -> some View {
        let card = skin.color(\.card)
        let foil = stage == .foil
        let rim: AnyShapeStyle = foil
            ? AnyShapeStyle(LinearGradient(colors: [Color(rgb: 0xF6D27A), Color(rgb: 0xB8862E), Color(rgb: 0xFBE7A8), Color(rgb: 0x9C6B1E)],
                                           startPoint: .topLeading, endPoint: .bottomTrailing))
            : AnyShapeStyle(hue)
        switch skin.style.button {
        case .hex:
            content
                .background(RoundedRectangle(cornerRadius: 20).fill(card))
                .overlay(RoundedRectangle(cornerRadius: 20).strokeBorder(rim, lineWidth: 4))
                .overlay { if foil { DexFoilGlint(rim: RoundedRectangle(cornerRadius: 20).inset(by: 2), width: 4) } }
        case .pixelBlock:
            content
                .background(Rectangle().fill(card).hardShadow(skin.extra(2, or: \.line)))
                .overlay(Rectangle().strokeBorder(rim, lineWidth: 4))
                .overlay { if foil { DexFoilGlint(rim: Rectangle().inset(by: 2), width: 4) } }
        case .paperStitch:
            content.padding(3)
                .background(RoundedRectangle(cornerRadius: 16).fill(card).paperShadow())
                .overlay(RoundedRectangle(cornerRadius: 16).strokeBorder(rim, lineWidth: 3))
                .overlay { if foil { DexFoilGlint(rim: RoundedRectangle(cornerRadius: 16).inset(by: 1.5), width: 3) } }
                .overlay(StitchSeam(color: skin.color(\.dim), cornerRadius: 12, inset: 6, lineWidth: 1.2))
        case .sketchBox:
            let seed = SkinSeed.of(fund.id)
            content.padding(2)
                .background(SketchBoxShape(seed: seed, wobble: 2, overshoot: false).fill(card))
                .overlay(SketchBoxShape(seed: seed, wobble: 2)
                    .stroke(foil ? rim : AnyShapeStyle(skin.color(\.ink)), style: StrokeStyle(lineWidth: 3, lineCap: .round, lineJoin: .round)))
                .overlay { if foil { DexFoilGlint(rim: SketchBoxShape(seed: seed, wobble: 2), width: 3) } }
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

/// The foil card's shine, on its rim only (the owner, 2026-12-09: a foil card shines on its rim, not on the character; light over the character made
/// it look blurred). The gold rim glows softly all the time; a short rainbow-white glint runs once round it, then
/// rests, every four seconds. Under Reduce Motion and UI tests only the glow is drawn, so screenshots stay still.
struct DexFoilGlint<Rim: Shape>: View {
    let rim: Rim
    let width: CGFloat
    @Environment(\.motionReduced) private var reduceMotion

    var body: some View {
        ZStack {
            rim.stroke(Color(rgb: 0xFBE7A8).opacity(0.55), lineWidth: width)
                .blur(radius: 6)
            if !(reduceMotion || AmbientMotion.uiTesting) { glint }
        }
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }

    private var glint: some View {
        TimelineView(.animation) { context in
            let phase = Self.phase(context.date.timeIntervalSinceReferenceDate)
            rim.stroke(AngularGradient(stops: [
                .init(color: .clear, location: 0),
                .init(color: Color(rgb: 0xFF9AD8), location: 0.05),
                .init(color: .white, location: 0.09),
                .init(color: Color(rgb: 0x9AE8FF), location: 0.13),
                .init(color: Color(rgb: 0xFFF6A0), location: 0.17),
                .init(color: .clear, location: 0.23),
                .init(color: .clear, location: 1),
            ], center: .center, angle: .degrees(phase * 360 - 45)), lineWidth: width)
            .opacity(sin(.pi * phase))
        }
    }

    /// How far round the glint is (0 at the start, 1 a full lap): it goes round in the first 45% of each 4 s, then rests.
    nonisolated static func phase(_ time: TimeInterval) -> Double {
        let cycle = time.truncatingRemainder(dividingBy: 4) / 4
        return min(1, cycle / 0.45)
    }
}
