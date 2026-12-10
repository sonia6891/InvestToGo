import SwiftUI

/// One card slot in the 收藏冊.
struct DexBookSlot: Identifiable, Equatable {
    let fund: Fund
    /// No. in its series, from the unfiltered order (codes ascending): a filter or a search never renumbers.
    let number: Int
    let collected: Bool
    /// Collected, but the catalogue no longer lists it: the card stays in the book, marked 「已下市」.
    let delisted: Bool
    /// How far a collected card has grown (`DexCardStage`): a dark outline, in colour, or with the gold rim. Nil for a
    /// card not collected.
    var stage: DexCardStage? = nil
    var id: String { fund.id }
}

/// One series' shelf: every slot it holds and how many are collected.
struct DexBookShelf: Identifiable {
    let series: DexSeries
    let slots: [DexBookSlot]
    var got: Int { slots.filter(\.collected).count }
    /// Cards lit (held at some time) or foil, and foil alone.
    var lit: Int { slots.filter { ($0.stage ?? .shadow) >= .lit }.count }
    var foil: Int { slots.filter { $0.stage == .foil }.count }
    var total: Int { slots.count }
    /// Every card on the shelf collected. Read from the shelf itself, so 「已收齊」 shows the moment the last card is in.
    var complete: Bool { total > 0 && got == total }
    var id: String { series.rawValue }
}

/// The 收藏冊's contents, kept apart from the view so they can be tested. A series holds what `DexSeries.members`
/// says, the same membership its 收齊 achievement counts (DEX-SERIES-GOAL): the funds listed now, plus collected cards
/// the catalogue has dropped.
enum DexBook {
    /// Each series' slots in code order, numbered in it. A delisted card's fund comes from `fund` (the store's bare
    /// entry with the name it remembers).
    static func shelves(funds: [Fund], collected: [String: Date], stage: (String) -> DexCardStage? = { _ in nil },
                        fund: (String) -> Fund) -> [DexBookShelf] {
        let listed = Dictionary(funds.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
        return DexSeries.allCases.map { series -> DexBookShelf in
            let codes = DexSeries.members(series, funds: funds, collected: collected).sorted()
            let slots: [DexBookSlot] = codes.enumerated().map { (entry: (offset: Int, element: String)) -> DexBookSlot in
                let code: String = entry.element
                let known: Fund? = listed[code]
                return DexBookSlot(fund: known ?? fund(code), number: entry.offset + 1,
                                   collected: collected[code] != nil, delisted: known == nil,
                                   stage: collected[code] != nil ? (stage(code) ?? .shadow) : nil)
            }
            return DexBookShelf(series: series, slots: slots)
        }
    }

    /// 「已收集 got / total」 over every series, without building the slots (the 「我的圖鑑」 link).
    static func count(funds: [Fund], collected: [String: Date]) -> (got: Int, total: Int) {
        var got = 0, total = 0
        for series in DexSeries.allCases {
            let members = DexSeries.members(series, funds: funds, collected: collected)
            total += members.count
            got += members.filter { collected[$0] != nil }.count
        }
        return (got, total)
    }

    /// Whether `slot` answers the search `query`: its code or fund name for every card, and its character's name once
    /// collected (a card not collected yet keeps its character a surprise). Case and surrounding spaces are ignored;
    /// an empty query keeps everything.
    static func matches(_ slot: DexBookSlot, query: String) -> Bool {
        let wanted = query.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        guard !wanted.isEmpty else { return true }
        if slot.fund.id.lowercased().contains(wanted) || slot.fund.name.lowercased().contains(wanted) { return true }
        guard slot.collected, let name = DexCharacters.name(slot.fund.id) else { return false }
        return name.lowercased().contains(wanted)
    }
}

/// 圖鑑收藏冊 (spec 6.4): every ETF as a card slot, by series. A collected card shows its code and name and opens its
/// 圖鑑卡; one not collected yet is an outline with its code, and opens the fund's 詳情, which collects it. A collected
/// card the catalogue no longer lists stays, marked 「已下市」. The top says how many are collected; each series says
/// how far it is from 收齊 (an achievement). A search finds a card by code, name or (once collected) character.
struct DexBookView: View {
    @EnvironmentObject private var store: PortfolioStore
    @Environment(\.skin) private var skin
    @State private var series: DexSeries?
    @State private var onlyCollected = false
    @State private var query = ""
    private let columns = Array(repeating: GridItem(.flexible(), spacing: 8, alignment: .top), count: 3)

    private var searching: Bool { !query.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }

    var body: some View {
        let game = store.data.game ?? GameState()
        let shelves = DexBook.shelves(funds: store.dexFunds, collected: game.collected, stage: { store.dexStage($0) },
                                      fund: { store.dexFund($0) })
        let got = shelves.reduce(0) { $0 + $1.got }, total = shelves.reduce(0) { $0 + $1.total }
        let lit = shelves.reduce(0) { $0 + $1.lit }, foil = shelves.reduce(0) { $0 + $1.foil }
        let picked = shelves.filter { series == nil || $0.series == series }
        let found = picked.contains { !visible($0).isEmpty }
        Page {
            header(got: got, total: total, lit: lit, foil: foil).enterStagger(0)
            filters.enterStagger(1)
            ForEach(picked) { shelf in section(shelf) }
            if searching && !found {
                Text("找不到符合的卡。").skinFont(.body(13)).skinForeground(\.sub)
                    .accessibilityIdentifier("dex-book-no-match")
            }
            Text("打開一檔 ETF 的詳情就會收進圖鑑，先是剪影；持有後卡片點亮，持有滿 \(DexStage.foilDays) 天變成閃卡。收齊一個系列會解鎖成就。系列依名稱與基金類型歸類。")
                .skinFont(.body(11)).skinForeground(\.sub)
        }
        .navigationTitle("圖鑑收藏冊").navigationBarTitleDisplayMode(.inline)
        .toolbarBackground(.hidden, for: .navigationBar)
    }

    private func header(got: Int, total: Int, lit: Int, foil: Int) -> some View {
        let share: Double = total > 0 ? Double(got) / Double(total) : 0.0
        return HStack(alignment: .top, spacing: 8) {
            VStack(alignment: .leading, spacing: 6) {
                Text("存股獸收藏冊").skinFont(.body(12)).skinForeground(\.sub)
                Text("ETF 圖鑑").skinFont(.title(34)).skinForeground(\.ink)
                Text("已收集 \(got) / \(total)").skinFont(.mono(12)).skinForeground(\.sub)
                    .accessibilityIdentifier("dex-book-count")
                // A card is lit by holding the fund, and turns foil after `DexStage.foilDays` held (使用者 2026-12-09).
                Text("點亮 \(lit)・閃卡 \(foil)").skinFont(.mono(12)).skinForeground(\.ink)
                    .accessibilityIdentifier("dex-book-lit")
                SkinBar(value: share, height: 8, label: "收集進度")
                    .frame(width: 180)
                    .accessibilityHidden(true)
            }
            Spacer(minLength: 8)
            SkinImage(.find).frame(width: 96, height: 96).accessibilityHidden(true)
        }
    }

    /// The search box, then the series chips and 「只看已收集」.
    private var filters: some View {
        VStack(alignment: .leading, spacing: 8) {
            SkinSearchField(text: $query, prompt: "搜尋代號、名稱或角色", identifier: "dex-book-search")
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 6) {
                    SkinChip("全部", selected: series == nil) { series = nil }
                    ForEach(DexSeries.allCases, id: \.self) { item in
                        SkinChip(item.rawValue, selected: series == item) { series = series == item ? nil : item }
                    }
                    SkinChip("只看已收集", selected: onlyCollected) { onlyCollected.toggle() }
                        .accessibilityIdentifier("dex-book-only-collected")
                }
            }
        }
    }

    /// The slots of `shelf` the chips and the search keep.
    private func visible(_ shelf: DexBookShelf) -> [DexBookSlot] {
        shelf.slots.filter { (!onlyCollected || $0.collected) && DexBook.matches($0, query: query) }
    }

    /// A series: its tag, 「got / total」 and 「已收齊」, then its slots. While searching, a series with no match is
    /// left out.
    @ViewBuilder private func section(_ shelf: DexBookShelf) -> some View {
        let shown = visible(shelf)
        if !(searching && shown.isEmpty) {
            VStack(alignment: .leading, spacing: 10) {
                HStack(spacing: 8) {
                    SkinTag(shelf.series.rawValue)
                    Text("\(shelf.got) / \(shelf.total)").skinFont(.mono(12)).skinForeground(\.sub)
                    Spacer(minLength: 4)
                    if shelf.complete {
                        Text("已收齊").skinFont(.title(12)).foregroundStyle(skin.color(\.accent))
                    }
                }
                .accessibilityElement(children: .combine)
                .accessibilityIdentifier("dex-book-series-\(Achievements.seriesId(shelf.series))")
                if shown.isEmpty {
                    Text(onlyCollected ? "這個系列還沒有收集的卡。" : "這個系列目前沒有 ETF。")
                        .skinFont(.body(12)).skinForeground(\.sub)
                } else {
                    LazyVGrid(columns: columns, spacing: 8) {
                        ForEach(shown) { item in slot(item, series: shelf.series) }
                    }
                }
            }
            .padding(.top, 6)
        }
    }

    /// The growth stage of a held fund's monster (企劃 1); nil when the fund is not held.
    private func growthStage(_ code: String) -> MonsterStage? {
        guard store.data.holdings.contains(where: { $0.symbol == code }) else { return nil }
        return store.monsterGrowth(for: code).stage
    }

    @ViewBuilder private func slot(_ item: DexBookSlot, series: DexSeries) -> some View {
        let fund = item.fund
        if item.collected {
            NavigationLink(value: AppRoute.dexCard(fund.id)) { DexBookFace(slot: item, series: series, growth: growthStage(fund.id)) }
                .buttonStyle(.plain)
                .accessibilityLabel((item.delisted ? "\(fund.id) \(fund.name)，已收集，已下市" : "\(fund.id) \(fund.name)，已收集")
                    + (growthStage(fund.id).map { $0 == .unheld ? "" : "，怪獸\($0.label)" } ?? ""))
                .accessibilityHint("打開圖鑑卡")
                .accessibilityIdentifier("dex-slot-\(fund.id)")
        } else {
            NavigationLink(value: fund) { DexBookFace(slot: item, series: series) }
                .buttonStyle(.plain)
                .accessibilityLabel("\(fund.id)，尚未收集")
                .accessibilityHint("打開詳情就會收進圖鑑")
                .accessibilityIdentifier("dex-slot-\(fund.id)")
        }
    }
}

/// A small card in the book, in the skin's card shapes (`skinSlotFrame`): the light paper and accent edge of the full
/// card when collected, a dashed outline when not. Every slot has a square picture so the rows stay even: the
/// character once collected (the series' object for a fund listed after this build, which has none), a 「？」 before.
struct DexBookFace: View {
    let slot: DexBookSlot
    let series: DexSeries
    /// The monster's growth stage on the real holding (企劃 1); nil for a fund not held.
    var growth: MonsterStage? = nil
    @Environment(\.skin) private var skin

    var body: some View {
        let paper = skin.lightText ? skin.colors.ink : skin.colors.card
        let text = slot.collected ? skin.onFill(paper) : skin.color(\.sub)
        let seed = SkinSeed.of(slot.fund.id)
        VStack(alignment: .leading, spacing: 4) {
            picture(text: text, tile: skin.cardShape(cornerRadius: 8, seed: seed))
                .accessibilityHidden(true)
            Text("No.\(String(format: "%03d", slot.number))").skinFont(.mono(9)).tracking(0.8)
            Text(slot.fund.id).skinFont(.big(22)).lineLimit(1).minimumScaleFactor(0.5)
            Text(slot.collected ? slot.fund.name : "？？？").skinFont(.body(10)).lineLimit(1)
            if slot.delisted {
                Text("已下市").skinFont(.mono(9)).opacity(0.75)
            }
            // 企劃 1: a held fund's monster shows how far it has grown, right in the book.
            if let growth, growth != .unheld {
                Text(growth.label).skinFont(.mono(9)).foregroundStyle(skin.color(\.accent))
                    .accessibilityLabel("成長階段 \(growth.label)")
            }
        }
        .foregroundStyle(text)
        .frame(maxWidth: .infinity, minHeight: 74, alignment: .leading)
        .padding(10)
        .skinSlotFrame(filled: slot.collected, fill: Color(rgb: paper), rim: slot.stage == .foil ? Color(rgb: 0xF4C24E) : nil,
                       cornerRadius: 12, lineWidth: slot.stage == .foil ? 3 : 2, seed: seed)
        // A foil card's rim glows, as on the full card (`DexFoilGlint`); the picture is never lit.
        .shadow(color: slot.stage == .foil ? Color(rgb: 0xFBE7A8).opacity(0.7) : .clear, radius: 6)
        .contentShape(Rectangle())
    }

    @ViewBuilder private func picture(text: Color, tile: AnyShape) -> some View {
        if slot.collected, DexCharacters.asset(slot.fund.id) != nil {
            let shadow = slot.stage == .shadow
            CharacterArt(code: slot.fund.id, interpolation: .medium).aspectRatio(1, contentMode: .fit)
                // Not held yet: the character as a dark outline (`DexCardStage.shadow`).
                .grayscale(shadow ? 1 : 0).brightness(shadow ? -0.5 : 0)
                .clipShape(tile)
        } else if slot.collected {
            tile.fill(text.opacity(0.08)).aspectRatio(1, contentMode: .fit)
                .overlay(SkinImage(DexCard.art(series)).padding(14))
        } else {
            tile.fill(text.opacity(0.08)).aspectRatio(1, contentMode: .fit)
                .overlay(Text("？").skinFont(.big(28)))
        }
    }
}

/// 「我的圖鑑 N / M ›」: opens the 收藏冊 from 找 ETF and 成就. Counts what the book counts, delisted cards included.
struct DexBookLink: View {
    @EnvironmentObject private var store: PortfolioStore
    @Environment(\.skin) private var skin

    var body: some View {
        let count = DexBook.count(funds: store.dexFunds, collected: (store.data.game ?? GameState()).collected)
        NavigationLink(value: AppRoute.dexBook) {
            Text("我的圖鑑 \(count.got) / \(count.total)　›")
                .skinFont(.mono(12))
                .foregroundStyle(skin.lightText ? skin.color(\.accent) : skin.color(\.ink))
                .frame(minHeight: 44, alignment: .leading)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityHint("打開圖鑑收藏冊")
        .accessibilityIdentifier("dex-book-link")
    }
}
