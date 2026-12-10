import SwiftUI

/// 圖鑑收藏冊 (spec 6.4): every ETF as a card slot, by series. A collected card shows its code and name and opens its
/// 圖鑑卡; one not collected yet is an outline with its code, and opens the fund's 詳情, which collects it. The top says
/// how many are collected; each series says how far it is from 收齊 (an achievement).
struct DexBookView: View {
    @EnvironmentObject private var store: PortfolioStore
    @Environment(\.skin) private var skin
    @State private var series: DexSeries?
    @State private var onlyCollected = false
    private let columns = Array(repeating: GridItem(.flexible(), spacing: 8, alignment: .top), count: 3)

    var body: some View {
        let game = store.data.game ?? GameState()
        let funds = store.dexFunds
        let got = funds.filter { game.collected[$0.id] != nil }.count
        Page {
            header(got: got, total: funds.count).enterStagger(0)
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
            .enterStagger(1)
            ForEach(series.map { [$0] } ?? DexSeries.allCases, id: \.self) { item in
                section(item, funds: funds, game: game)
            }
            Text("打開一檔 ETF 的詳情就會收進圖鑑，不用買。收齊一個系列會解鎖成就。系列依名稱與基金類型歸類。")
                .skinFont(.body(11)).skinForeground(\.sub)
        }
        .navigationTitle("圖鑑收藏冊").navigationBarTitleDisplayMode(.inline)
        .toolbarBackground(.hidden, for: .navigationBar)
    }

    private func header(got: Int, total: Int) -> some View {
        HStack(alignment: .top, spacing: 8) {
            VStack(alignment: .leading, spacing: 6) {
                Text("DEX×\(String(format: "%03d", got))").skinFont(.mono(11)).tracking(1.5).skinForeground(\.sub)
                Text("ETF 圖鑑").skinFont(.title(34)).skinForeground(\.ink)
                Text("已收集 \(got) / \(total)").skinFont(.mono(12)).skinForeground(\.sub)
                    .accessibilityIdentifier("dex-book-count")
                bar(got: got, total: total).frame(width: 180)
            }
            Spacer(minLength: 8)
            SkinImage(.find).frame(width: 96, height: 96).accessibilityHidden(true)
        }
    }

    private func bar(got: Int, total: Int) -> some View {
        GeometryReader { proxy in
            ZStack(alignment: .leading) {
                Capsule().fill(skin.color(\.line))
                Capsule().fill(skin.color(\.accent))
                    .frame(width: total > 0 ? max(got > 0 ? 6 : 0, proxy.size.width * CGFloat(got) / CGFloat(total)) : 0)
            }
        }
        .frame(height: 6)
        .accessibilityHidden(true)
    }

    @ViewBuilder private func section(_ item: DexSeries, funds: [Fund], game: GameState) -> some View {
        let all = funds.filter { DexSeries.of($0) == item }.sorted { $0.id < $1.id }
        let shown = onlyCollected ? all.filter { game.collected[$0.id] != nil } : all
        let got = all.filter { game.collected[$0.id] != nil }.count
        let complete = game.unlocked[Achievements.seriesId(item)] != nil
        VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 8) {
                SkinTag(item.rawValue)
                Text("\(got) / \(all.count)").skinFont(.mono(12)).skinForeground(\.sub)
                Spacer(minLength: 4)
                if complete {
                    Text("已收齊").skinFont(.title(12)).foregroundStyle(skin.color(\.accent))
                }
            }
            .accessibilityElement(children: .combine)
            .accessibilityIdentifier("dex-book-series-\(Achievements.seriesId(item))")
            if shown.isEmpty {
                Text(onlyCollected ? "這個系列還沒有收集的卡。" : "這個系列目前沒有 ETF。")
                    .skinFont(.body(12)).skinForeground(\.sub)
            } else {
                LazyVGrid(columns: columns, spacing: 8) {
                    ForEach(shown) { fund in
                        let number = (all.firstIndex(of: fund) ?? 0) + 1
                        slot(fund, number: number, collected: game.collected[fund.id] != nil)
                    }
                }
            }
        }
        .padding(.top, 6)
    }

    @ViewBuilder private func slot(_ fund: Fund, number: Int, collected: Bool) -> some View {
        if collected {
            NavigationLink(value: AppRoute.dexCard(fund.id)) { face(fund, number: number, collected: true) }
                .buttonStyle(.plain)
                .accessibilityLabel("\(fund.id) \(fund.name)，已收集")
                .accessibilityHint("打開圖鑑卡")
                .accessibilityIdentifier("dex-slot-\(fund.id)")
        } else {
            NavigationLink(value: fund) { face(fund, number: number, collected: false) }
                .buttonStyle(.plain)
                .accessibilityLabel("\(fund.id)，尚未收集")
                .accessibilityHint("打開詳情就會收進圖鑑")
                .accessibilityIdentifier("dex-slot-\(fund.id)")
        }
    }

    /// A small card: the light paper and accent edge of the full card when collected, a dashed outline when not.
    /// A collected card shows its character; one not collected yet keeps the same square with a 「？」, so the rows
    /// stay even and the character is the reveal.
    private func face(_ fund: Fund, number: Int, collected: Bool) -> some View {
        let paper = skin.lightText ? skin.colors.ink : skin.colors.card
        let text = collected ? skin.onFill(paper) : skin.color(\.sub)
        let tile = RoundedRectangle(cornerRadius: 8, style: .continuous)
        return VStack(alignment: .leading, spacing: 4) {
            if let asset = DexCharacters.asset(fund.id) {
                Group {
                    if collected {
                        Image(asset).resizable().interpolation(.medium).scaledToFit().clipShape(tile)
                    } else {
                        tile.fill(text.opacity(0.08)).aspectRatio(1, contentMode: .fit)
                            .overlay(Text("？").skinFont(.big(28)))
                    }
                }
                .accessibilityHidden(true)
            }
            Text("No.\(String(format: "%03d", number))").skinFont(.mono(9)).tracking(0.8)
            Text(fund.id).skinFont(.big(22)).lineLimit(1).minimumScaleFactor(0.5)
            Text(collected ? fund.name : "？？？").skinFont(.body(10)).lineLimit(1)
            // 企劃 1: a held fund's monster shows how far it has grown, right in the book.
            if collected {
                let stage = store.monsterGrowth(for: fund.id).stage
                if stage != .unheld {
                    Text(stage.label).skinFont(.mono(9)).foregroundStyle(skin.color(\.accent))
                        .accessibilityLabel("成長階段 \(stage.label)")
                }
            }
        }
        .foregroundStyle(text)
        .frame(maxWidth: .infinity, minHeight: 74, alignment: .leading)
        .padding(10)
        .background {
            if collected {
                RoundedRectangle(cornerRadius: 12).fill(Color(rgb: paper))
                    .overlay(RoundedRectangle(cornerRadius: 12).strokeBorder(skin.color(\.accent), lineWidth: 2))
            } else {
                RoundedRectangle(cornerRadius: 12).strokeBorder(skin.color(\.dim), style: StrokeStyle(lineWidth: 1.5, dash: [4, 3]))
            }
        }
        .contentShape(Rectangle())
    }
}

/// 「我的圖鑑 N / M ›」: opens the 收藏冊 from 找 ETF and 成就.
struct DexBookLink: View {
    @EnvironmentObject private var store: PortfolioStore
    @Environment(\.skin) private var skin

    var body: some View {
        let funds = store.dexFunds
        let collected = (store.data.game ?? GameState()).collected
        let got = funds.filter { collected[$0.id] != nil }.count
        NavigationLink(value: AppRoute.dexBook) {
            Text("我的圖鑑 \(got) / \(funds.count)　›")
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
